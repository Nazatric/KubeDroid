package ai.kubedroid.core.sandbox

/**
 * The in-guest multiplexer process, embedded as source and piped into the
 * ONE persistent engine session (`sh -c '… cat > sessiond.py && exec
 * python3 -u sessiond.py'`). Python3 ships with the Toolset stage.
 *
 * Contract (see [SessionCodec]): stdin/stdout carry the tab+base64 line
 * protocol; every guest operation — one-shot `exec`, named long-lived
 * children (`spawn` for Xvfb/openbox/opencode serve/claude/shell), their
 * streamed output and lifecycle — rides this single process. Nothing else
 * may open a second engine exec against a leased store.
 *
 * The source deliberately contains no `$` and no triple quotes so it can
 * live in a Kotlin raw string untouched.
 */
object SessionDaemon {

    /** Guest path; written and exec'd by the session bootstrap command. */
    const val GUEST_PATH = "/root/.sandbox-shared/sessiond.py"

    val SOURCE: String = """
import base64
import os
import signal
import subprocess
import sys
import threading
import time

OUT = sys.stdout
# Guest cwd: /root inside the container (root-owned); fall back to the
# current directory so the daemon still runs in restricted environments.
CWD = "/root" if os.access("/root", os.W_OK) else os.getcwd()
WLOCK = threading.Lock()
CHILDREN = {}
CLOCK = threading.Lock()
STOP = [False]
EXEC_PROCS = set()
ECLOCK = threading.Lock()


def send(line):
    with WLOCK:
        OUT.write(line)
        OUT.write("\n")
        OUT.flush()


def b64(data):
    if isinstance(data, str):
        data = data.encode("utf-8", "replace")
    return base64.b64encode(data).decode("ascii")


def unb64(text):
    return base64.b64decode(text.encode("ascii"))


def reply(rid, code, payload):
    send("res\t" + str(rid) + "\t" + str(code) + "\t" + b64(payload))


def evt(kind, key, data):
    send("evt\t" + kind + "\t" + str(key) + "\t" + b64(data))


def parse_env(args, index):
    env = dict(os.environ)
    count = int(args[index])
    index += 1
    for _ in range(count):
        env[unb64(args[index]).decode("utf-8", "replace")] = unb64(args[index + 1]).decode("utf-8", "replace")
        index += 2
    return env, index


def pump(name, stream, kind):
    try:
        while True:
            line = stream.readline()
            if line == "":
                break
            evt(kind, name, line.rstrip("\n"))
    except Exception:
        pass
    finally:
        try:
            stream.close()
        except Exception:
            pass


def reaper(name, proc):
    code = proc.wait()
    evt("exit", name, str(code))
    with CLOCK:
        if CHILDREN.get(name) is not None and CHILDREN[name].proc is proc:
            del CHILDREN[name]


def op_exec(rid, args):
    script = unb64(args[0]).decode("utf-8", "replace")
    try:
        # The host frames timeouts in milliseconds; 0 (or negative) = none.
        timeout_s = float(args[1]) / 1000.0
    except Exception:
        timeout_s = 0.0
    env, _ = parse_env(args, 2)
    proc = subprocess.Popen(
        ["/bin/sh", "-c", script],
        env=env,
        cwd=CWD,
        # DEVNULL: one-shot scripts must never inherit (and steal lines
        # from) the protocol stdin — the daemon owns that channel alone.
        stdin=subprocess.DEVNULL,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
        text=True,
        encoding="utf-8",
        errors="replace",
        bufsize=1,
    )
    with ECLOCK:
        EXEC_PROCS.add(proc)
    lines = []
    budget = [262144]
    started = time.time()

    def reader():
        try:
            while True:
                line = proc.stdout.readline()
                if line == "":
                    break
                line = line.rstrip("\n")
                evt("line", rid, line)
                if budget[0] > 0:
                    lines.append(line)
                    budget[0] -= len(line) + 1
        except Exception:
            pass

    thread = threading.Thread(target=reader, daemon=True)
    thread.start()
    while True:
        try:
            code = proc.wait(timeout=0.2)
            break
        except subprocess.TimeoutExpired:
            if timeout_s > 0 and (time.time() - started) > timeout_s:
                proc.kill()
                proc.wait()
                with ECLOCK:
                    EXEC_PROCS.discard(proc)
                reply(rid, -9, "\n".join(lines))
                return
    thread.join(timeout=2.0)
    with ECLOCK:
        EXEC_PROCS.discard(proc)
    reply(rid, code, "\n".join(lines))


def op_spawn(rid, args):
    name = unb64(args[0]).decode("utf-8", "replace")
    argc = int(args[1])
    index = 2
    argv = []
    for _ in range(argc):
        argv.append(unb64(args[index]).decode("utf-8", "replace"))
        index += 1
    env, _ = parse_env(args, index)
    with CLOCK:
        existing = CHILDREN.get(name)
        if existing is not None and existing.proc.poll() is None:
            reply(rid, -1, "child already running: " + name)
            return
        proc = subprocess.Popen(
            argv,
            env=env,
            cwd=CWD,
            # Own stdin pipe: children can never read the protocol channel.
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            encoding="utf-8",
            errors="replace",
            bufsize=1,
            start_new_session=True,
        )
        CHILDREN[name] = type("Rec", (), {"proc": proc})()
    reply(rid, 0, str(proc.pid))
    threading.Thread(target=pump, args=(name, proc.stdout, "out"), daemon=True).start()
    threading.Thread(target=pump, args=(name, proc.stderr, "err"), daemon=True).start()
    threading.Thread(target=reaper, args=(name, proc), daemon=True).start()


def find_child(args):
    name = unb64(args[0]).decode("utf-8", "replace")
    with CLOCK:
        rec = CHILDREN.get(name)
    return name, (rec.proc if rec is not None else None)


def op_kill(rid, args):
    name, proc = find_child(args)
    if proc is None:
        reply(rid, 0, "not running")
        return
    try:
        proc.terminate()
    except Exception:
        pass
    deadline = time.time() + 3.0
    while proc.poll() is None and time.time() < deadline:
        time.sleep(0.1)
    if proc.poll() is None:
        try:
            proc.kill()
        except Exception:
            pass
    reply(rid, 0, "killed")


def op_status(rid, args):
    name, proc = find_child(args)
    if proc is None:
        reply(rid, 0, "0")
        return
    code = proc.poll()
    reply(rid, 0, ("0" if code is not None else "1") + "\t" + str(proc.pid))


def op_write(rid, args):
    name, proc = find_child(args)
    if proc is None or proc.stdin is None:
        reply(rid, 1, "no such child stdin: " + name)
        return
    try:
        # Text-mode stdin wants str; the frame carries raw bytes.
        proc.stdin.write(unb64(args[1]).decode("utf-8", "replace"))
        proc.stdin.flush()
        reply(rid, 0, "")
    except Exception as error:
        reply(rid, 1, str(error))


def op_close_stdin(rid, args):
    name, proc = find_child(args)
    if proc is not None and proc.stdin is not None:
        try:
            proc.stdin.close()
        except Exception:
            pass
    reply(rid, 0, "")


def kill_all():
    with ECLOCK:
        execs = list(EXEC_PROCS)
    for proc in execs:
        try:
            proc.kill()
        except Exception:
            pass
    with CLOCK:
        records = list(CHILDREN.items())
    for _, rec in records:
        try:
            rec.proc.terminate()
        except Exception:
            pass
    deadline = time.time() + 2.0
    for _, rec in records:
        while rec.proc.poll() is None and time.time() < deadline:
            time.sleep(0.1)
        if rec.proc.poll() is None:
            try:
                rec.proc.kill()
            except Exception:
                pass


def op_shutdown(rid, args):
    reply(rid, 0, "bye")
    kill_all()
    STOP[0] = True


HANDLERS = {
    "ping": lambda rid, args: reply(rid, 0, "pong"),
    "exec": op_exec,
    "spawn": op_spawn,
    "kill": op_kill,
    "status": op_status,
    "write": op_write,
    "close_stdin": op_close_stdin,
    "shutdown": op_shutdown,
}


def handle(signum, frame):
    kill_all()
    os._exit(0)


signal.signal(signal.SIGTERM, handle)
signal.signal(signal.SIGINT, handle)

for stream in (sys.stdin, sys.stdout):
    try:
        stream.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

while not STOP[0]:
    line = sys.stdin.readline()
    if line == "":
        break
    parts = line.rstrip("\n").split("\t")
    if len(parts) < 3:
        continue
    rid = parts[1]
    op = parts[2]
    args = parts[3:]
    handler = HANDLERS.get(op)
    if handler is None:
        reply(rid, 127, "unknown op: " + op)
        continue

    def run(handler=handler, rid=rid, args=args):
        try:
            handler(rid, args)
        except Exception as error:
            reply(rid, 1, "daemon error: " + str(error))

    threading.Thread(target=run, daemon=True).start()

kill_all()
"""
}

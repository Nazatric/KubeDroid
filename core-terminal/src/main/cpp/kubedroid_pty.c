/* SPDX-License-Identifier: MIT */
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>
#include <sys/types.h>
#include <sys/wait.h>
#include <termios.h>
#include <unistd.h>

static char *copy_jstring(JNIEnv *env, jstring value) {
    if (value == NULL) return NULL;
    const char *utf = (*env)->GetStringUTFChars(env, value, NULL);
    if (utf == NULL) return NULL;
    size_t length = strlen(utf) + 1U;
    char *copy = malloc(length);
    if (copy != NULL) memcpy(copy, utf, length);
    (*env)->ReleaseStringUTFChars(env, value, utf);
    return copy;
}

static char **copy_string_array(JNIEnv *env, jobjectArray values) {
    if (values == NULL) return NULL;
    jsize count = (*env)->GetArrayLength(env, values);
    char **result = calloc((size_t) count + 1U, sizeof(char *));
    if (result == NULL) return NULL;
    for (jsize i = 0; i < count; ++i) {
        jstring item = (jstring) (*env)->GetObjectArrayElement(env, values, i);
        result[i] = copy_jstring(env, item);
        if (item != NULL) (*env)->DeleteLocalRef(env, item);
        if (result[i] == NULL) {
            for (jsize j = 0; j < i; ++j) free(result[j]);
            free(result);
            return NULL;
        }
    }
    return result;
}

static void free_string_array(char **values) {
    if (values == NULL) return;
    for (size_t i = 0; values[i] != NULL; ++i) free(values[i]);
    free(values);
}

JNIEXPORT jint JNICALL
Java_dev_nazatric_kubedroid_core_terminal_NativePtyBridge_nativeSpawnPty(
        JNIEnv *env, jobject thiz, jstring executable_value, jobjectArray argv_value,
        jobjectArray envp_value, jstring working_dir_value, jint rows, jint cols,
        jintArray out_pid) {
    (void) thiz;
    if (out_pid == NULL || (*env)->GetArrayLength(env, out_pid) < 1) return -EINVAL;

    char *executable = copy_jstring(env, executable_value);
    char *working_dir = copy_jstring(env, working_dir_value);
    char **argv = copy_string_array(env, argv_value);
    char **envp = copy_string_array(env, envp_value);
    if (executable == NULL || executable[0] == '\0' || argv == NULL || argv[0] == NULL || envp == NULL) {
        free(executable);
        free(working_dir);
        free_string_array(argv);
        free_string_array(envp);
        return -ENOMEM;
    }

    int master_fd = open("/dev/ptmx", O_RDWR | O_CLOEXEC);
    if (master_fd < 0) goto parent_error;
    if (grantpt(master_fd) != 0 || unlockpt(master_fd) != 0) goto master_error;

    char slave_path[128];
    int path_result = ptsname_r(master_fd, slave_path, sizeof(slave_path));
    if (path_result != 0) {
        errno = path_result;
        goto master_error;
    }

    struct winsize window = {0};
    window.ws_row = (unsigned short) (rows < 1 ? 1 : rows > 500 ? 500 : rows);
    window.ws_col = (unsigned short) (cols < 1 ? 1 : cols > 500 ? 500 : cols);
    if (ioctl(master_fd, TIOCSWINSZ, &window) != 0) goto master_error;
    long max_fd = sysconf(_SC_OPEN_MAX);
    if (max_fd < 0 || max_fd > 65536) max_fd = 1024;

    pid_t child = fork();
    if (child < 0) goto master_error;
    if (child == 0) {
        if (setsid() < 0) _exit(127);
        int slave_fd = open(slave_path, O_RDWR);
        if (slave_fd < 0 || ioctl(slave_fd, TIOCSCTTY, 0) != 0) _exit(127);
        if (dup2(slave_fd, STDIN_FILENO) < 0 || dup2(slave_fd, STDOUT_FILENO) < 0 ||
            dup2(slave_fd, STDERR_FILENO) < 0) _exit(127);
        if (slave_fd > STDERR_FILENO) close(slave_fd);
        for (int fd = 3; fd < (int) max_fd; ++fd) close(fd);

        struct sigaction action;
        memset(&action, 0, sizeof(action));
        action.sa_handler = SIG_DFL;
        sigemptyset(&action.sa_mask);
        sigaction(SIGPIPE, &action, NULL);
        sigaction(SIGINT, &action, NULL);
        sigaction(SIGQUIT, &action, NULL);
        sigaction(SIGCHLD, &action, NULL);
        if (working_dir != NULL && working_dir[0] != '\0' && chdir(working_dir) != 0) _exit(127);
        execve(executable, argv, envp);
        _exit(127);
    }

    (*env)->SetIntArrayRegion(env, out_pid, 0, 1, (jint[]) { (jint) child });
    free(executable);
    free(working_dir);
    free_string_array(argv);
    free_string_array(envp);
    return master_fd;

master_error: {
        int error = errno == 0 ? EIO : errno;
        close(master_fd);
        free(executable);
        free(working_dir);
        free_string_array(argv);
        free_string_array(envp);
        return -error;
    }
parent_error: {
        int error = errno == 0 ? EIO : errno;
        free(executable);
        free(working_dir);
        free_string_array(argv);
        free_string_array(envp);
        return -error;
    }
}

JNIEXPORT jint JNICALL
Java_dev_nazatric_kubedroid_core_terminal_NativePtyBridge_nativeResizePty(
        JNIEnv *env, jobject thiz, jint master_fd, jint rows, jint cols) {
    (void) env;
    (void) thiz;
    if (master_fd < 0) return -EBADF;
    struct winsize window = {0};
    window.ws_row = (unsigned short) (rows < 1 ? 1 : rows > 500 ? 500 : rows);
    window.ws_col = (unsigned short) (cols < 1 ? 1 : cols > 500 ? 500 : cols);
    if (ioctl(master_fd, TIOCSWINSZ, &window) != 0) return -errno;
    return 0;
}

JNIEXPORT jint JNICALL
Java_dev_nazatric_kubedroid_core_terminal_NativePtyBridge_nativeWaitForExit(
        JNIEnv *env, jobject thiz, jint pid) {
    (void) env;
    (void) thiz;
    if (pid <= 0) return -EINVAL;
    int status = 0;
    pid_t result;
    do { result = waitpid((pid_t) pid, &status, 0); } while (result < 0 && errno == EINTR);
    if (result < 0) return -errno;
    if (WIFEXITED(status)) return WEXITSTATUS(status);
    if (WIFSIGNALED(status)) return 128 + WTERMSIG(status);
    return -ECHILD;
}

JNIEXPORT jint JNICALL
Java_dev_nazatric_kubedroid_core_terminal_NativePtyBridge_nativeSignalProcessGroup(
        JNIEnv *env, jobject thiz, jint pid, jint signal_number) {
    (void) env;
    (void) thiz;
    if (pid <= 0) return -EINVAL;
    if (signal_number != SIGHUP && signal_number != SIGTERM && signal_number != SIGKILL) return -EINVAL;
    if (kill(-(pid_t) pid, signal_number) == 0) return 0;
    int group_error = errno;
    if (group_error == ESRCH && kill((pid_t) pid, signal_number) == 0) return 0;
    return -errno;
}

JNIEXPORT void JNICALL
Java_dev_nazatric_kubedroid_core_terminal_NativePtyBridge_nativeCloseFd(
        JNIEnv *env, jobject thiz, jint fd) {
    (void) env;
    (void) thiz;
    if (fd >= 0) close(fd);
}

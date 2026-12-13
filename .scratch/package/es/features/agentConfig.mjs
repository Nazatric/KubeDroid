import Icons from "../Amp/index.mjs";
import Icons$1 from "../Antigravity/index.mjs";
import Icons$2 from "../CherryStudio/index.mjs";
import Icons$3 from "../Claude/index.mjs";
import Icons$4 from "../ClaudeCode/index.mjs";
import Icons$5 from "../Cline/index.mjs";
import Icons$6 from "../CodeBuddy/index.mjs";
import Icons$7 from "../CodeFlicker/index.mjs";
import Icons$8 from "../Codex/index.mjs";
import Icons$9 from "../Copilot/index.mjs";
import Icons$10 from "../Coze/index.mjs";
import Icons$11 from "../Cursor/index.mjs";
import Icons$12 from "../Devin/index.mjs";
import Icons$13 from "../Dify/index.mjs";
import Icons$14 from "../Flowith/index.mjs";
import Icons$15 from "../Gemini/index.mjs";
import Icons$16 from "../GeminiCLI/index.mjs";
import Icons$17 from "../GithubCopilot/index.mjs";
import Icons$18 from "../Goose/index.mjs";
import Icons$19 from "../HermesAgent/index.mjs";
import Icons$20 from "../Junie/index.mjs";
import Icons$21 from "../KiloCode/index.mjs";
import Icons$22 from "../Kimi/index.mjs";
import Icons$23 from "../LobeHub/index.mjs";
import Icons$24 from "../Manus/index.mjs";
import Icons$25 from "../MetaAI/index.mjs";
import Icons$26 from "../Microsoft/index.mjs";
import Icons$27 from "../N8n/index.mjs";
import Icons$28 from "../Notion/index.mjs";
import Icons$29 from "../OpenAI/index.mjs";
import Icons$30 from "../OpenClaw/index.mjs";
import Icons$31 from "../OpenCode/index.mjs";
import Icons$32 from "../OpenHands/index.mjs";
import Icons$33 from "../OpenWebUI/index.mjs";
import Icons$34 from "../Qoder/index.mjs";
import Icons$35 from "../Qwen/index.mjs";
import Icons$36 from "../Replit/index.mjs";
import Icons$37 from "../RooCode/index.mjs";
import Icons$38 from "../Trae/index.mjs";
import Icons$39 from "../Windsurf/index.mjs";
import Icons$40 from "../Zencoder/index.mjs";
import Icons$41 from "../ZeroOne/index.mjs";
//#region src/features/agentConfig.ts
const agentMappings = [
	{
		Icon: Icons$23,
		keywords: [
			"lobehub",
			"lobechat",
			"lobe-chat",
			"lobe-agent",
			"lobe-ai",
			"lobeai",
			"lobe"
		]
	},
	{
		Icon: Icons$4,
		keywords: [
			"claude-code",
			"claudecode",
			"claude-co"
		]
	},
	{
		Icon: Icons$3,
		keywords: [
			"claude-desktop",
			"open-claude",
			"claude"
		]
	},
	{
		Icon: Icons$8,
		keywords: ["codex"]
	},
	{
		Icon: Icons$29,
		keywords: [
			"openai",
			"chatgpt",
			"gpt"
		]
	},
	{
		Icon: Icons$22,
		keywords: [
			"kimi-cli",
			"kimi-code",
			"kimi",
			"kimiclaw",
			"kimi-claw"
		]
	},
	{
		Icon: Icons$30,
		keywords: [
			"open-claw",
			"openclaw",
			"dewu-smartclaw",
			"nanoclaw",
			"zeroclaw",
			"goclaw",
			"clawhub",
			"catpaw",
			"copaw",
			"clawdbot",
			"moltbot",
			"claw"
		]
	},
	{
		Icon: Icons$19,
		keywords: ["hermes"]
	},
	{
		Icon: Icons$24,
		keywords: ["manus"]
	},
	{
		Icon: Icons$2,
		keywords: ["cherry-studio", "cherrystudio"]
	},
	{
		Icon: Icons$11,
		keywords: ["cursor"]
	},
	{
		Icon: Icons,
		keywords: ["amp"]
	},
	{
		Icon: Icons$17,
		keywords: [
			"github-copilot-cli",
			"github-copilot",
			"githubcopilot",
			"vscode-copilot",
			"copilot-cli",
			"github"
		]
	},
	{
		Icon: Icons$9,
		keywords: ["copilot"]
	},
	{
		Icon: Icons$16,
		keywords: ["geminicli", "gemini-cli"]
	},
	{
		Icon: Icons$15,
		keywords: ["gemini-scout", "gemini"]
	},
	{
		Icon: Icons$21,
		keywords: [
			"kilo-code",
			"kilocode",
			"kilo",
			"kiro-cli",
			"kiro"
		]
	},
	{
		Icon: Icons$20,
		keywords: ["junie"]
	},
	{
		Icon: Icons$36,
		keywords: ["replit"]
	},
	{
		Icon: Icons$39,
		keywords: ["windsurf"]
	},
	{
		Icon: Icons$5,
		keywords: ["cline"]
	},
	{
		Icon: Icons$31,
		keywords: [
			"open-code",
			"opencode",
			"openwork",
			"open-code-go",
			"opencodego",
			"opencodecodingplan",
			"open-code-zen",
			"opencodezen"
		]
	},
	{
		Icon: Icons$32,
		keywords: ["open-hands", "openhands"]
	},
	{
		Icon: Icons$37,
		keywords: ["roo-code", "roocode"]
	},
	{
		Icon: Icons$18,
		keywords: ["goose"]
	},
	{
		Icon: Icons$38,
		keywords: [
			"trae-ide",
			"trae-ai",
			"traeb",
			"trae"
		]
	},
	{
		Icon: Icons$40,
		keywords: ["zencoder"]
	},
	{
		Icon: Icons$10,
		keywords: ["coze-coding", "coze"]
	},
	{
		Icon: Icons$13,
		keywords: ["dify"]
	},
	{
		Icon: Icons$1,
		keywords: ["antigravity", "google"]
	},
	{
		Icon: Icons$34,
		keywords: ["qoder-work", "qoder"]
	},
	{
		Icon: Icons$35,
		keywords: ["qwen-code", "qwen"]
	},
	{
		Icon: Icons$26,
		keywords: [
			"windows",
			"vscode",
			"micode"
		]
	},
	{
		Icon: Icons$33,
		keywords: ["openwebui-bridge", "openwebui"]
	},
	{
		Icon: Icons$7,
		keywords: ["codeflicker"]
	},
	{
		Icon: Icons$14,
		keywords: ["iflow", "flowith"]
	},
	{
		Icon: Icons$41,
		keywords: [
			"agent-zero",
			"agentzero",
			"agent0"
		]
	},
	{
		Icon: Icons$25,
		keywords: ["meta-ai", "metaai"]
	},
	{
		Icon: Icons$27,
		keywords: ["n8n"]
	},
	{
		Icon: Icons$28,
		keywords: ["notion"]
	},
	{
		Icon: Icons$6,
		keywords: ["code-buddy", "codebuddy"]
	},
	{
		Icon: Icons$12,
		keywords: ["devin", "cognition"]
	}
];
//#endregion
export { agentMappings };

//# sourceMappingURL=agentConfig.mjs.map
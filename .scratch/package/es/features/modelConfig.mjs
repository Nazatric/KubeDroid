import Icons from "../Ace/index.mjs";
import Icons$1 from "../Adobe/index.mjs";
import Icons$2 from "../Ai2/index.mjs";
import Icons$3 from "../Ai21/index.mjs";
import Icons$4 from "../Ai360/index.mjs";
import Icons$5 from "../AiHubMix/index.mjs";
import Icons$6 from "../AiMass/index.mjs";
import Icons$7 from "../AionLabs/index.mjs";
import Icons$8 from "../Anthropic/index.mjs";
import Icons$9 from "../Arcee/index.mjs";
import Icons$10 from "../AssemblyAI/index.mjs";
import Icons$11 from "../Aws/index.mjs";
import Icons$12 from "../Aya/index.mjs";
import Icons$13 from "../BAAI/index.mjs";
import Icons$14 from "../Baichuan/index.mjs";
import Icons$15 from "../BaiduCloud/index.mjs";
import Icons$16 from "../Bilibili/index.mjs";
import Icons$17 from "../BilibiliIndex/index.mjs";
import Icons$18 from "../BurnCloud/index.mjs";
import Icons$19 from "../ByteDance/index.mjs";
import Icons$20 from "../ChatGLM/index.mjs";
import Icons$21 from "../Claude/index.mjs";
import Icons$22 from "../CodeGeeX/index.mjs";
import Icons$23 from "../CogView/index.mjs";
import Icons$24 from "../Cohere/index.mjs";
import Icons$25 from "../Cursor/index.mjs";
import Icons$26 from "../Dalle/index.mjs";
import Icons$27 from "../Dbrx/index.mjs";
import Icons$28 from "../DeepCogito/index.mjs";
import Icons$29 from "../DeepMind/index.mjs";
import Icons$30 from "../DeepSeek/index.mjs";
import Icons$31 from "../Dolphin/index.mjs";
import Icons$32 from "../Doubao/index.mjs";
import Icons$33 from "../ElevenLabs/index.mjs";
import Icons$34 from "../EssentialAI/index.mjs";
import Icons$35 from "../Fireworks/index.mjs";
import Icons$36 from "../FishAudio/index.mjs";
import Icons$37 from "../Flux/index.mjs";
import Icons$38 from "../Gemini/index.mjs";
import Icons$39 from "../Gemma/index.mjs";
import Icons$40 from "../GLMV/index.mjs";
import Icons$41 from "../Google/index.mjs";
import Icons$42 from "../Grok/index.mjs";
import Icons$43 from "../Hunyuan/index.mjs";
import Icons$44 from "../IBM/index.mjs";
import Icons$45 from "../Ideogram/index.mjs";
import Icons$46 from "../Inception/index.mjs";
import Icons$47 from "../Inflection/index.mjs";
import Icons$48 from "../InternLM/index.mjs";
import Icons$49 from "../Jimeng/index.mjs";
import Icons$50 from "../Jina/index.mjs";
import Icons$51 from "../Kling/index.mjs";
import Icons$52 from "../Kolors/index.mjs";
import Icons$53 from "../Kwaipilot/index.mjs";
import Icons$54 from "../LG/index.mjs";
import Icons$55 from "../Liquid/index.mjs";
import Icons$56 from "../LLaVA/index.mjs";
import Icons$57 from "../LongCat/index.mjs";
import Icons$58 from "../Menlo/index.mjs";
import Icons$59 from "../Meta/index.mjs";
import Icons$60 from "../Microsoft/index.mjs";
import Icons$61 from "../Minimax/index.mjs";
import Icons$62 from "../Mistral/index.mjs";
import Icons$63 from "../Moonshot/index.mjs";
import Icons$64 from "../Morph/index.mjs";
import Icons$65 from "../Muse/index.mjs";
import Icons$66 from "../NanoBanana/index.mjs";
import Icons$67 from "../NousResearch/index.mjs";
import Icons$68 from "../Nova/index.mjs";
import Icons$69 from "../Nvidia/index.mjs";
import Icons$70 from "../OpenAI/index.mjs";
import Icons$71 from "../OpenChat/index.mjs";
import Icons$72 from "../OpenRouter/index.mjs";
import Icons$73 from "../PaLM/index.mjs";
import Icons$74 from "../Perplexity/index.mjs";
import Icons$75 from "../Phind/index.mjs";
import Icons$76 from "../Qiniu/index.mjs";
import Icons$77 from "../Qwen/index.mjs";
import Icons$78 from "../Relace/index.mjs";
import Icons$79 from "../Rwkv/index.mjs";
import Icons$80 from "../SenseNova/index.mjs";
import Icons$81 from "../Skywork/index.mjs";
import Icons$82 from "../Sora/index.mjs";
import Icons$83 from "../Spark/index.mjs";
import Icons$84 from "../Stability/index.mjs";
import Icons$85 from "../Stepfun/index.mjs";
import Icons$86 from "../Suno/index.mjs";
import Icons$87 from "../TII/index.mjs";
import Icons$88 from "../TypeSafeAI/index.mjs";
import Icons$89 from "../Udio/index.mjs";
import Icons$90 from "../UnionAlpha/index.mjs";
import Icons$91 from "../Upstage/index.mjs";
import Icons$92 from "../V0/index.mjs";
import Icons$93 from "../VertexAI/index.mjs";
import Icons$94 from "../Voyage/index.mjs";
import Icons$95 from "../Wenxin/index.mjs";
import Icons$96 from "../XiaomiMiMo/index.mjs";
import Icons$97 from "../Yi/index.mjs";
import Icons$98 from "../ZAI/index.mjs";
//#region src/features/modelConfig.ts
const modelMappings = [
	{
		Icon: Icons$70,
		keywords: ["gpt-3"],
		props: { type: "gpt3" }
	},
	{
		Icon: Icons$70,
		keywords: ["gpt-4"],
		props: { type: "gpt4" }
	},
	{
		Icon: Icons$70,
		keywords: ["gpt-5"],
		props: { type: "gpt5" }
	},
	{
		Icon: Icons$82,
		keywords: ["sora"]
	},
	{
		Icon: Icons$70,
		keywords: ["gpt-oss"],
		props: { type: "oss" }
	},
	{
		Icon: Icons$70,
		keywords: [
			"o1-",
			"^o1",
			"/o1",
			"o3-",
			"^o3",
			"/o3",
			"o4-",
			"^o4",
			"/o4"
		],
		props: { type: "o1" }
	},
	{
		Icon: Icons$26,
		keywords: ["dalle", "dall-e"]
	},
	{
		Icon: Icons$32,
		keywords: ["^seed-(tts|icl)-"]
	},
	{
		Icon: Icons$70,
		keywords: [
			"text-embedding-",
			"tts-",
			"whisper-",
			"codex",
			"davinci",
			"babbage",
			"omni-moderation",
			"text-moderation",
			"text-adb",
			"text-ada",
			"computer-use"
		],
		props: { type: "platform" }
	},
	{
		Icon: Icons$70,
		keywords: [
			"^gpt-",
			"/gpt-",
			"openai"
		]
	},
	{
		Icon: Icons$40,
		keywords: [
			"^glm-(.*)v",
			"/glm-(.*)v",
			"-glm-(.*)v"
		]
	},
	{
		Icon: Icons$98,
		keywords: [
			"^glm-5",
			"/glm-5",
			"/glm5",
			"-glm-4",
			"^glm-4",
			"/glm-4",
			"/glm4",
			"-glm-5"
		]
	},
	{
		Icon: Icons$20,
		keywords: [
			"^glm-",
			"/glm-",
			"chatglm",
			"-glm-"
		]
	},
	{
		Icon: Icons$22,
		keywords: ["^codegeex", "/codegeex"]
	},
	{
		Icon: Icons$21,
		keywords: ["claude"]
	},
	{
		Icon: Icons$8,
		keywords: ["anthropic"]
	},
	{
		Icon: Icons$11,
		keywords: ["titan"]
	},
	{
		Icon: Icons$35,
		keywords: ["accounts/fireworks/models/fire"]
	},
	{
		Icon: Icons$48,
		keywords: ["internlm", "internvl"]
	},
	{
		Icon: Icons$67,
		keywords: [
			"deephermes",
			"hermes",
			"genstruct",
			"minos"
		]
	},
	{
		Icon: Icons$69,
		keywords: [
			"nemotron",
			"openreasoning",
			"nemoretriever",
			"neva-",
			"nv-"
		]
	},
	{
		Icon: Icons$59,
		keywords: ["llama", "/l3"]
	},
	{
		Icon: Icons$56,
		keywords: ["llava"]
	},
	{
		Icon: Icons$66,
		keywords: [
			"gemini-3.1-flash-image-preview",
			"gemini-3-pro-image-preview",
			"gemini-\\d+(?:\\.\\d+)?-(?:flash(?:-lite)?|pro)-image(?:-preview)?(?::|$)",
			"nanobanana",
			"nano-banana"
		]
	},
	{
		Icon: Icons$38,
		keywords: ["gemini"]
	},
	{
		Icon: Icons$29,
		keywords: [
			"^imagen-",
			"/imagen-",
			"^imagen\\d/",
			"/imagen\\d"
		]
	},
	{
		Icon: Icons$39,
		keywords: ["gemma"]
	},
	{
		Icon: Icons$63,
		keywords: ["kimi", "moonshot"]
	},
	{
		Icon: Icons$76,
		keywords: ["qiniu"]
	},
	{
		Icon: Icons$77,
		keywords: [
			"qwen",
			"qwq",
			"qvq",
			"wanx",
			"wan\\d/",
			"wan\\d\\.\\d-",
			"tongyi",
			"gte-rerank"
		]
	},
	{
		Icon: Icons$61,
		keywords: [
			"minimax",
			"abab",
			"^image-",
			"^speech-"
		]
	},
	{
		Icon: Icons$62,
		keywords: [
			"mistral",
			"mixtral",
			"codestral",
			"mathstral",
			"/mn-",
			"pixtral",
			"ministral",
			"magistral",
			"devstral",
			"voxtral"
		]
	},
	{
		Icon: Icons$74,
		keywords: ["pplx", "sonar"]
	},
	{
		Icon: Icons$97,
		keywords: [
			"^yi-",
			"/yi-",
			"-yi-"
		]
	},
	{
		Icon: Icons$72,
		keywords: ["^openrouter"]
	},
	{
		Icon: Icons$78,
		keywords: ["^relace-", "/relace-"]
	},
	{
		Icon: Icons$9,
		keywords: [
			"^trinity-",
			"/trinity-",
			"afm-4.5b",
			"caller-large",
			"spotlight",
			"maestro-reasoning",
			"virtuoso-medium-v2",
			"virtuoso-large",
			"coder-large",
			"arcee-blitz"
		]
	},
	{
		Icon: Icons$34,
		keywords: ["^rnj-", "/rnj-"]
	},
	{
		Icon: Icons$28,
		keywords: [
			"^deepcogito-",
			"/deepcogito-",
			"^cogito-",
			"/cogito-"
		]
	},
	{
		Icon: Icons$64,
		keywords: ["^morph-", "/morph-"]
	},
	{
		Icon: Icons$2,
		keywords: ["^olmo-", "/olmo-"]
	},
	{
		Icon: Icons$46,
		keywords: ["^mercury", "/mercury"]
	},
	{
		Icon: Icons$71,
		keywords: ["^openchat"]
	},
	{
		Icon: Icons$12,
		keywords: ["aya"]
	},
	{
		Icon: Icons$24,
		keywords: ["command"]
	},
	{
		Icon: Icons$27,
		keywords: ["dbrx"]
	},
	{
		Icon: Icons$85,
		keywords: ["step"]
	},
	{
		Icon: Icons$6,
		keywords: ["taichu"]
	},
	{
		Icon: Icons$4,
		keywords: ["360gpt", "360zhinao"]
	},
	{
		Icon: Icons$14,
		keywords: ["baichuan"]
	},
	{
		Icon: Icons$79,
		keywords: ["rwkv", "/eagle-"]
	},
	{
		Icon: Icons$95,
		keywords: ["ernie", "irag"]
	},
	{
		Icon: Icons$50,
		keywords: ["^jina", "/jina"]
	},
	{
		Icon: Icons$49,
		keywords: [
			"^jimeng-",
			"/jimeng-",
			"seedream",
			"seededit",
			"seedance-"
		]
	},
	{
		Icon: Icons$32,
		keywords: ["^ep-", "doubao-"]
	},
	{
		Icon: Icons$51,
		keywords: [
			"^kling",
			"kling-",
			"klingai"
		]
	},
	{
		Icon: Icons$43,
		keywords: [
			"hunyuan",
			"hy3",
			"hy4"
		]
	},
	{
		Icon: Icons$36,
		keywords: [
			"^d_",
			"^g_",
			"^wd_",
			"^s2(\\.1)?-pro",
			"^drama-\\d",
			"^s1$",
			"^fish-audio/"
		]
	},
	{
		Icon: Icons$33,
		keywords: ["^eleven_"]
	},
	{
		Icon: Icons$19,
		keywords: [
			"skylark",
			"seed-",
			"bytedance"
		]
	},
	{
		Icon: Icons$18,
		keywords: ["burncloud"]
	},
	{
		Icon: Icons$84,
		keywords: [
			"stable-diffusion",
			"stable-video",
			"stable-cascade",
			"sdxl",
			"stablelm",
			"^stable-",
			"^sd3",
			"^sd2",
			"^sd1"
		]
	},
	{
		Icon: Icons$37,
		keywords: ["flux"]
	},
	{
		Icon: Icons$86,
		keywords: ["suno"]
	},
	{
		Icon: Icons$60,
		keywords: [
			"wizardlm",
			"/phi-",
			"^phi-",
			"-phi-",
			"mai-",
			"microsoft"
		]
	},
	{
		Icon: Icons$1,
		keywords: ["firefly"]
	},
	{
		Icon: Icons$3,
		keywords: [
			"jamba",
			"^j2-",
			"ai21"
		]
	},
	{
		Icon: Icons$91,
		keywords: ["^solar-", "/solar"]
	},
	{
		Icon: Icons$73,
		keywords: ["palm"]
	},
	{
		Icon: Icons$80,
		keywords: ["SenseChat", "SenseNova"]
	},
	{
		Icon: Icons$42,
		keywords: ["^grok-", "/grok-"]
	},
	{
		Icon: Icons$45,
		keywords: [
			"ideogram",
			"^v_1",
			"^v_2",
			"^v3$",
			"^upscale$",
			"^describe$"
		]
	},
	(
	/** Muse (Meta) models; match before the broad iFlyTek Spark keyword. */
	{
		Icon: Icons$65,
		keywords: ["(^|/)muse-(spark|wonder|image|video)($|-)"]
	}),
	{
		Icon: Icons$83,
		keywords: [
			"spark",
			"general$",
			"generalv3$",
			"generalv3.5$",
			"4.0ultra$",
			"pro-128k$",
			"^max-32k$",
			"^lite$",
			"^x1$"
		]
	},
	{
		Icon: Icons$89,
		keywords: ["udio"]
	},
	{
		Icon: Icons$90,
		keywords: [
			"union-alpha",
			"unionalpha",
			"pareto"
		]
	},
	{
		Icon: Icons$30,
		keywords: ["deepseek"]
	},
	{
		Icon: Icons$94,
		keywords: ["voyage"]
	},
	{
		Icon: Icons$10,
		keywords: ["assemblyai"]
	},
	{
		Icon: Icons$55,
		keywords: ["liquid", "lfm"]
	},
	{
		Icon: Icons$47,
		keywords: ["inflection-"]
	},
	{
		Icon: Icons$7,
		keywords: ["aion-"]
	},
	{
		Icon: Icons$5,
		keywords: ["aihubmix"]
	},
	{
		Icon: Icons$92,
		keywords: ["^v0-"]
	},
	{
		Icon: Icons$93,
		keywords: [
			"^veo-",
			"/veo-",
			"^veo3"
		]
	},
	{
		Icon: Icons$41,
		keywords: [
			"google",
			"learnlm",
			"nano-banana"
		]
	},
	{
		Icon: Icons$23,
		keywords: ["cogview"]
	},
	{
		Icon: Icons$52,
		keywords: ["kolors"]
	},
	{
		Icon: Icons$15,
		keywords: ["baidu", "qianfan"]
	},
	{
		Icon: Icons$75,
		keywords: ["phind"]
	},
	{
		Icon: Icons$31,
		keywords: ["dolphin"]
	},
	{
		Icon: Icons$44,
		keywords: ["ibm", "granite"]
	},
	{
		Icon: Icons$81,
		keywords: ["skywork"]
	},
	{
		Icon: Icons$17,
		keywords: ["bilibili-index", "index-tts"]
	},
	{
		Icon: Icons$16,
		keywords: ["bilibili"]
	},
	{
		Icon: Icons$54,
		keywords: [
			"kmmlu",
			"exaone",
			"lgai"
		]
	},
	{
		Icon: Icons$87,
		keywords: ["falcon"]
	},
	{
		Icon: Icons$58,
		keywords: [
			"menlo",
			"lucy",
			"jan-nano"
		]
	},
	{
		Icon: Icons$57,
		keywords: ["longcat"]
	},
	{
		Icon: Icons$53,
		keywords: ["kat-"]
	},
	{
		Icon: Icons$68,
		keywords: ["^nova-", "/nova-"]
	},
	{
		Icon: Icons$96,
		keywords: ["^mimo-", "/mimo-"]
	},
	{
		Icon: Icons$13,
		keywords: [
			"^baai",
			"^bge-",
			"/bge-",
			"touchd",
			"robobrain"
		]
	},
	{
		Icon: Icons,
		keywords: ["ace-step"]
	},
	{
		Icon: Icons$25,
		keywords: [
			"^composer",
			"/composer",
			"-composer"
		]
	},
	{
		Icon: Icons$88,
		keywords: ["(^|/)jev($|-)", "typesafe"]
	}
];
//#endregion
export { modelMappings };

//# sourceMappingURL=modelConfig.mjs.map
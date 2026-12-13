import { COLOR_GPT_3, COLOR_GPT_4, COLOR_GPT_5, COLOR_OSS, COLOR_O_1, COLOR_PLATFORM, COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/OpenAI/index.ts
const Icons = Icon;
Icons.Text = Icon$1;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.colorGpt3 = COLOR_GPT_3;
Icons.colorGpt4 = COLOR_GPT_4;
Icons.colorGpt5 = COLOR_GPT_5;
Icons.colorO1 = COLOR_O_1;
Icons.colorO3 = COLOR_O_1;
Icons.colorOss = COLOR_OSS;
Icons.colorPlatform = COLOR_PLATFORM;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
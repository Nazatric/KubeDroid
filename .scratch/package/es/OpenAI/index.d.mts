import Avatar from "./components/Avatar.mjs";
import Combine from "./components/Combine.mjs";
import Icon from "./components/Mono.mjs";
import Icon$1 from "./components/Text.mjs";
//#region src/OpenAI/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  Combine: typeof Combine;
  Text: typeof Icon$1;
  colorGpt3: string;
  colorGpt4: string;
  colorGpt5?: string;
  colorO1: string;
  colorO3: string;
  colorOss?: string;
  colorPlatform?: string;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
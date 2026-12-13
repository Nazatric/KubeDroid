import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Color.mjs";
import Combine from "./components/Combine.mjs";
import Icon$1 from "./components/Mono.mjs";
import Icon$2 from "./components/Text.mjs";
//#region src/Gemma/index.d.ts
export type CompoundedIcon = typeof Icon$1 & {
  Avatar: typeof Avatar;
  Color: typeof Icon;
  Combine: typeof Combine;
  Simple: typeof Icon;
  Text: typeof Icon$2;
  colorGradient: string;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
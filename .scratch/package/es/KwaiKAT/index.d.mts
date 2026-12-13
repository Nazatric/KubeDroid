import Avatar from "./components/Avatar.mjs";
import Combine from "./components/Combine.mjs";
import Icon from "./components/Mono.mjs";
import Icon$1 from "./components/Text.mjs";
import Icon$2 from "./components/TextColor.mjs";
//#region src/KwaiKAT/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  Combine: typeof Combine;
  Text: typeof Icon$1;
  TextColor: typeof Icon$2;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
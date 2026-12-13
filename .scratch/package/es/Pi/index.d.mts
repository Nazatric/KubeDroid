import Avatar from "./components/Avatar.mjs";
import Combine from "./components/Combine.mjs";
import Icon from "./components/Mono.mjs";
import "./components/Text.mjs";
//#region src/Pi/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  Combine: typeof Combine;
  Text: typeof Icon;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
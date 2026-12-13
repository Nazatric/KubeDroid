import Avatar from "./components/Avatar.mjs";
import Combine from "./components/Combine.mjs";
import Icon from "./components/Mono.mjs";
import Icon$1 from "./components/Text.mjs";
//#region src/Cursor/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  Combine: typeof Combine;
  Text: typeof Icon$1;
  colorBottom: string;
  colorLeft: string;
  colorPrimary: string;
  colorRight: string;
  colorTopLight: string;
  colorTopWhite: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
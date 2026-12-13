import Icon from "./components/Text.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Color.mjs";
import Combine from "./components/Combine.mjs";
import Icon$2 from "./components/Mono.mjs";
//#region src/ZeroOne/index.d.ts
export type CompoundedIcon = typeof Icon$2 & {
  Avatar: typeof Avatar;
  Color: typeof Icon$1;
  Combine: typeof Combine;
  Text: typeof Icon;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Text.mjs";
import "./components/Brand.mjs";
import Icon$1 from "./components/BrandColor.mjs";
import Combine from "./components/Combine.mjs";
import Icon$2 from "./components/Mono.mjs";
//#region src/Ai21/index.d.ts
export type CompoundedIcon = typeof Icon$2 & {
  Avatar: typeof Avatar;
  Brand: typeof Icon;
  BrandColor: typeof Icon$1;
  Combine: typeof Combine;
  Text: typeof Icon;
  colorGradient: string;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
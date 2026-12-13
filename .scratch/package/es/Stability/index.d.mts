import Icon from "./components/Text.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/BrandColor.mjs";
import Icon$2 from "./components/BrandMono.mjs";
import Icon$3 from "./components/Color.mjs";
import Combine from "./components/Combine.mjs";
import Icon$4 from "./components/Mono.mjs";
//#region src/Stability/index.d.ts
export type CompoundedIcon = typeof Icon$4 & {
  Avatar: typeof Avatar;
  Brand: typeof Icon$2;
  BrandColor: typeof Icon$1;
  Color: typeof Icon$3;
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
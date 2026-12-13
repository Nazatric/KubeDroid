import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Brand.mjs";
import Icon$1 from "./components/BrandColor.mjs";
import Icon$2 from "./components/Color.mjs";
import Combine from "./components/Combine.mjs";
import Icon$3 from "./components/Mono.mjs";
import Icon$4 from "./components/Text.mjs";
//#region src/CrewAI/index.d.ts
export type CompoundedIcon = typeof Icon$3 & {
  Avatar: typeof Avatar;
  Brand: typeof Icon;
  BrandColor: typeof Icon$1;
  Color: typeof Icon$2;
  Combine: typeof Combine;
  Text: typeof Icon$4;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
import Avatar from "./components/Avatar.mjs";
import Icon from "./components/BrandMono.mjs";
import Icon$1 from "./components/Mono.mjs";
//#region src/Replicate/index.d.ts
export type CompoundedIcon = typeof Icon$1 & {
  Avatar: typeof Avatar;
  Brand: typeof Icon;
  Text: typeof Icon;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
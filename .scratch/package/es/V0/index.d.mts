import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Mono.mjs";
//#region src/V0/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
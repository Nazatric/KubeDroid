import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Mono.mjs";
import Icon$1 from "./components/Text.mjs";
//#region src/XiaomiMiMo/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  Text: typeof Icon$1;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
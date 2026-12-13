import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Mono.mjs";
import Text from "./components/Text.mjs";
//#region src/Jina/index.d.ts
export type CompoundedIcon = typeof Icon & {
  Avatar: typeof Avatar;
  Text: typeof Text;
  colorPrimary: string;
  title: string;
};
declare const Icons: CompoundedIcon;
//#endregion
export { Icons as default };
//# sourceMappingURL=index.d.mts.map
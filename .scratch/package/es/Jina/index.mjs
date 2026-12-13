import { COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Text from "./components/Text.mjs";
//#region src/Jina/index.ts
const Icons = Icon;
Icons.Text = Text;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
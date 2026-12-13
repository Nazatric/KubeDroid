import { COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Color.mjs";
import Icon$2 from "./components/TextCn.mjs";
import Combine from "./components/Combine.mjs";
import Icon$3 from "./components/Text.mjs";
//#region src/AlibabaCloud/index.ts
const Icons = Icon;
Icons.Color = Icon$1;
Icons.Text = Icon$3;
Icons.TextCn = Icon$2;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
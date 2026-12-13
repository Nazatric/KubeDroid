import { COLOR_PRIMARY, TITLE } from "./style.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon from "./components/Color.mjs";
import Icon$1 from "./components/Mono.mjs";
import Icon$2 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Search1API/index.ts
const Icons = Icon$1;
Icons.Color = Icon;
Icons.Text = Icon$2;
Icons.Avatar = Avatar;
Icons.Combine = Combine;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
import { COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Color.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Mono.mjs";
import Icon$2 from "./components/Text.mjs";
import Icon$3 from "./components/TextColor.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Civitai/index.ts
const Icons = Icon$1;
Icons.Color = Icon;
Icons.Text = Icon$2;
Icons.TextColor = Icon$3;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
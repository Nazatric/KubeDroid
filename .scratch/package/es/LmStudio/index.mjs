import { COLOR_GRADIENT, COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/LmStudio/index.ts
const Icons = Icon;
Icons.Text = Icon$1;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.colorGradient = COLOR_GRADIENT;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
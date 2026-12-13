import { COLOR_GRADIENT, COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Color.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Mono.mjs";
import Icon$2 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Hailuo/index.ts
const Icons = Icon$1;
Icons.Color = Icon;
Icons.Text = Icon$2;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.colorGradient = COLOR_GRADIENT;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
import { COLOR_GRADIENT, COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Color.mjs";
import Icon$2 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
import Icon$3 from "./components/Simple.mjs";
//#region src/Gemma/index.ts
const Icons = Icon;
Icons.Color = Icon$1;
Icons.Text = Icon$2;
Icons.Simple = Icon$3;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.colorGradient = COLOR_GRADIENT;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
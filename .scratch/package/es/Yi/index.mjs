import { COLOR_PRIMARY } from "./style.mjs";
import Icon from "./components/Color.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Mono.mjs";
import Icon$2 from "../ZeroOne/components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Yi/index.ts
const Icons = Icon$1;
Icons.Color = Icon;
Icons.Text = Icon$2;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = "Yi";
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
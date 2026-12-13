import { COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Color.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
import Icon$2 from "./components/Mono.mjs";
//#region src/LlamaIndex/index.ts
const Icons = Icon$2;
Icons.Color = Icon;
Icons.Text = Icon$1;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
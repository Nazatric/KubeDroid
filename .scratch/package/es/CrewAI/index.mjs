import { COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Color.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/Brand.mjs";
import Icon$2 from "./components/BrandColor.mjs";
import Icon$3 from "./components/Mono.mjs";
import Icon$4 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/CrewAI/index.ts
const Icons = Icon$3;
Icons.Color = Icon;
Icons.Text = Icon$4;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.Brand = Icon$1;
Icons.BrandColor = Icon$2;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
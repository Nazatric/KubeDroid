import { COLOR_GRADIENT, COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Text.mjs";
import Icon$1 from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$2 from "./components/BrandColor.mjs";
import Icon$3 from "./components/BrandMono.mjs";
import Icon$4 from "./components/Color.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Stability/index.ts
const Icons = Icon$1;
Icons.Color = Icon$4;
Icons.Text = Icon;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.Brand = Icon$3;
Icons.BrandColor = Icon$2;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.colorGradient = COLOR_GRADIENT;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
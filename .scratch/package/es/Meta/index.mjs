import { COLOR_GRADIENT, COLOR_PRIMARY, TITLE } from "./style.mjs";
import Icon from "./components/Mono.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/BrandColor.mjs";
import Icon$2 from "./components/BrandMono.mjs";
import Icon$3 from "./components/Color.mjs";
import Icon$4 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Meta/index.ts
const Icons = Icon;
Icons.Color = Icon$3;
Icons.Text = Icon$4;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.Brand = Icon$2;
Icons.BrandColor = Icon$1;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.colorGradient = COLOR_GRADIENT;
Icons.title = TITLE;
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
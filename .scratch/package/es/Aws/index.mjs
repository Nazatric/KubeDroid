import { COLOR_PRIMARY } from "./style.mjs";
import Icon from "./components/Color.mjs";
import Avatar from "./components/Avatar.mjs";
import Icon$1 from "./components/BrandColor.mjs";
import Icon$2 from "./components/BrandMono.mjs";
import Icon$3 from "./components/Mono.mjs";
import Icon$4 from "./components/Text.mjs";
import Combine from "./components/Combine.mjs";
//#region src/Aws/index.ts
const Icons = Icon$3;
Icons.Color = Icon;
Icons.Text = Icon$4;
Icons.Combine = Combine;
Icons.Avatar = Avatar;
Icons.Brand = Icon$2;
Icons.BrandColor = Icon$1;
Icons.colorPrimary = COLOR_PRIMARY;
Icons.title = "AWS";
//#endregion
export { Icons as default };

//# sourceMappingURL=index.mjs.map
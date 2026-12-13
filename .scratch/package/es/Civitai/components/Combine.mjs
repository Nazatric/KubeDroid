"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, COMBINE_TEXT_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Color.mjs";
import Icon$1 from "./Mono.mjs";
import Icon$2 from "./Text.mjs";
import Icon$3 from "./TextColor.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Civitai/components/Combine.tsx
const Combine = memo(({ type = "mono", ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon: type === "color" ? Icon : Icon$1,
		Text: type === "color" ? Icon$3 : Icon$2,
		"aria-label": TITLE,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: COMBINE_TEXT_MULTIPLE,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
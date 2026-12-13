"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COLOR_PRIMARY, COMBINE_SPACE_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/ComfyUI/components/Combine.tsx
const Combine = memo(({ type = "mono", ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Text: Icon,
		"aria-label": TITLE,
		color: type === "color" ? COLOR_PRIMARY : void 0,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: 1,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Text.mjs";
import Icon$1 from "./TextColor.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Anspire/components/Combine.tsx
const Combine = memo(({ type = "mono", ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Text: type === "color" ? Icon$1 : Icon,
		"aria-label": TITLE,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: 1,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
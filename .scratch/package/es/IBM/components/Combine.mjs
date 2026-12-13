"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import "../style.mjs";
import Icon from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/IBM/components/Combine.tsx
const Combine = memo(({ ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Text: Icon,
		"aria-label": "IBM",
		spaceMultiple: 0,
		textMultiple: 1,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
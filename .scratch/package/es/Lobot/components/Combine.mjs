"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, COMBINE_TEXT_MULTIPLE, COMBINE_TEXT_SHIFT_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import Icon$1 from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Lobot/components/Combine.tsx
const CombineText = memo(({ size = "1em", style, ...rest }) => {
	const shift = typeof size === "number" ? size / COMBINE_TEXT_MULTIPLE * COMBINE_TEXT_SHIFT_MULTIPLE : 0;
	return /* @__PURE__ */ jsx(Icon$1, {
		size,
		style: {
			transform: shift ? `translateY(${shift}px)` : void 0,
			...style
		},
		...rest
	});
});
const Combine = memo(({ ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon,
		Text: CombineText,
		"aria-label": TITLE,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: COMBINE_TEXT_MULTIPLE,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
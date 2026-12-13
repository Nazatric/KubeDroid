"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, COMBINE_TEXT_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "../../OpenAI/components/Mono.mjs";
import Icon$1 from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Dalle/components/Combine.tsx
const Combine = memo(({ extraStyle, size = 24, ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon,
		Text: Icon$1,
		"aria-label": TITLE,
		size,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: COMBINE_TEXT_MULTIPLE,
		extraStyle: {
			fontSize: size * .85,
			marginLeft: size * COMBINE_SPACE_MULTIPLE,
			...extraStyle
		},
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
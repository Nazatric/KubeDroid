"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, COMBINE_TEXT_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import Icon$1 from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/OpenAI/components/Combine.tsx
const Combine = memo(({ extraStyle, ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon,
		Text: Icon$1,
		"aria-label": TITLE,
		extraStyle: {
			fontWeight: 600,
			...extraStyle
		},
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: COMBINE_TEXT_MULTIPLE,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import Icon$1 from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/TopazLabs/components/Combine.tsx
const Combine = memo(({ ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon,
		Text: Icon$1,
		"aria-label": TITLE,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: 1,
		iconProps: { shape: "square" },
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
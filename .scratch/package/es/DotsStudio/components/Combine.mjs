"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { SPACE_MULTIPLE, TEXT_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import Icon$1 from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/DotsStudio/components/Combine.tsx
const Combine = memo(({ ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon,
		Text: Icon$1,
		"aria-label": TITLE,
		spaceMultiple: SPACE_MULTIPLE,
		textMultiple: TEXT_MULTIPLE,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
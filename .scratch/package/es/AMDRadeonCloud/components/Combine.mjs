"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, COMBINE_TEXT_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import Icon$1 from "./Color.mjs";
import Icon$2 from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/AMDRadeonCloud/components/Combine.tsx
const Combine = memo(({ type = "mono", ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		inverse: true,
		Icon: type === "color" ? Icon$1 : Icon,
		Text: Icon$2,
		"aria-label": TITLE,
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: COMBINE_TEXT_MULTIPLE,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
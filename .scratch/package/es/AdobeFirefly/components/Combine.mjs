"use client";
import IconCombine from "../../features/IconCombine/index.mjs";
import { COMBINE_SPACE_MULTIPLE, COMBINE_TEXT_MULTIPLE, TITLE } from "../style.mjs";
import Avatar from "./Avatar.mjs";
import Icon from "./Text.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/AdobeFirefly/components/Combine.tsx
const Combine = memo(({ iconProps, ...rest }) => {
	return /* @__PURE__ */ jsx(IconCombine, {
		Icon: Avatar,
		Text: Icon,
		"aria-label": TITLE,
		iconProps: {
			shape: "square",
			...iconProps
		},
		spaceMultiple: COMBINE_SPACE_MULTIPLE,
		textMultiple: COMBINE_TEXT_MULTIPLE,
		...rest
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
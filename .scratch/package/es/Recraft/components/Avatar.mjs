"use client";
import IconAvatar from "../../features/IconAvatar/index.mjs";
import { AVATAR_BACKGROUND, AVATAR_COLOR, AVATAR_ICON_MULTIPLE, AVATAR_ICON_MULTIPLE_SQUARE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Recraft/components/Avatar.tsx
const Avatar = memo(({ shape = "circle", ...rest }) => {
	const isSquare = shape === "square";
	return /* @__PURE__ */ jsx(IconAvatar, {
		Icon,
		"aria-label": TITLE,
		background: AVATAR_BACKGROUND,
		color: AVATAR_COLOR,
		iconMultiple: isSquare ? AVATAR_ICON_MULTIPLE_SQUARE : AVATAR_ICON_MULTIPLE,
		shape,
		iconStyle: isSquare ? {
			marginLeft: rest.size * .022,
			marginTop: -rest.size * .05
		} : {
			marginLeft: rest.size * .016,
			marginTop: -rest.size * .042
		},
		...rest
	});
});
//#endregion
export { Avatar as default };

//# sourceMappingURL=Avatar.mjs.map
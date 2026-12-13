"use client";
import IconAvatar from "../../features/IconAvatar/index.mjs";
import { AVATAR_BACKGROUND, AVATAR_COLOR, AVATAR_ICON_MULTIPLE, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Featherless/components/Avatar.tsx
const Avatar = memo(({ ...rest }) => {
	return /* @__PURE__ */ jsx(IconAvatar, {
		Icon,
		"aria-label": TITLE,
		background: AVATAR_BACKGROUND,
		color: AVATAR_COLOR,
		iconMultiple: AVATAR_ICON_MULTIPLE,
		iconStyle: {
			marginLeft: "10%",
			marginTop: "5%"
		},
		...rest
	});
});
//#endregion
export { Avatar as default };

//# sourceMappingURL=Avatar.mjs.map
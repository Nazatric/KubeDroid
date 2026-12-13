"use client";
import IconAvatar from "../../features/IconAvatar/index.mjs";
import { AVATAR_BACKGROUND, TITLE } from "../style.mjs";
import Icon from "./AvatarGlyph.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/GrokBot/components/Avatar.tsx
const Avatar = memo(({ ...rest }) => {
	return /* @__PURE__ */ jsx(IconAvatar, {
		Icon,
		"aria-label": TITLE,
		background: AVATAR_BACKGROUND,
		iconMultiple: 1,
		...rest
	});
});
//#endregion
export { Avatar as default };

//# sourceMappingURL=Avatar.mjs.map
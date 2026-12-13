"use client";
import IconAvatar from "../../features/IconAvatar/index.mjs";
import { AVATAR_BACKGROUND, AVATAR_COLOR, AVATAR_ICON_MULTIPLE, COLOR_GPT_3, COLOR_GPT_4, COLOR_GPT_5, COLOR_OSS, COLOR_O_1, COLOR_PLATFORM, TITLE } from "../style.mjs";
import Icon from "./Mono.mjs";
import { memo, useMemo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/OpenAI/components/Avatar.tsx
const Avatar = memo(({ type = "normal", ...rest }) => {
	const background = useMemo(() => {
		switch (type) {
			case "gpt3": return COLOR_GPT_3;
			case "gpt4": return COLOR_GPT_4;
			case "gpt5": return COLOR_GPT_5;
			case "o3":
			case "o1": return COLOR_O_1;
			case "oss": return COLOR_OSS;
			case "platform": return COLOR_PLATFORM;
			default: return AVATAR_BACKGROUND;
		}
	}, [type]);
	return /* @__PURE__ */ jsx(IconAvatar, {
		Icon,
		"aria-label": TITLE,
		background,
		color: AVATAR_COLOR,
		iconMultiple: AVATAR_ICON_MULTIPLE,
		...rest
	});
});
//#endregion
export { Avatar as default };

//# sourceMappingURL=Avatar.mjs.map
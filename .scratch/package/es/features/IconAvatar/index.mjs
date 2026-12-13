"use client";
import { getAvatarShadow } from "./util.mjs";
import { memo } from "react";
import { Center, useThemeMode } from "@lobehub/ui";
import { jsx } from "react/jsx-runtime";
//#region src/features/IconAvatar/index.tsx
const IconAvatar = memo(({ shape = "circle", color = "#fff", background, size, style, iconMultiple = .75, Icon, iconStyle, iconClassName, ...rest }) => {
	const { isDarkMode } = useThemeMode();
	return /* @__PURE__ */ jsx(Center, {
		flex: "none",
		style: {
			background,
			borderRadius: shape === "circle" ? "50%" : Math.floor(size * .1),
			boxShadow: getAvatarShadow(isDarkMode, background),
			color,
			height: size,
			overflow: "hidden",
			width: size,
			...style
		},
		...rest,
		children: Icon && /* @__PURE__ */ jsx(Icon, {
			className: iconClassName,
			color,
			size,
			style: {
				transform: `scale(${iconMultiple})`,
				...iconStyle
			}
		})
	});
});
//#endregion
export { IconAvatar as default };

//# sourceMappingURL=index.mjs.map
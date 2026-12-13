import DefaultAvatar$1 from "./DefaultIcon.mjs";
import { memo } from "react";
import { Center, cssVar } from "@lobehub/ui";
import { jsx } from "react/jsx-runtime";
//#region src/features/AgentIcon/DefaultAvatar.tsx
const DefaultAvatar = memo(({ shape = "circle", color, background, size, style, iconMultiple = .6, iconStyle, iconClassName }) => {
	return /* @__PURE__ */ jsx(Center, {
		flex: "none",
		style: {
			background: background || cssVar.colorFillSecondary,
			borderRadius: shape === "circle" ? "50%" : Math.floor(size * .1),
			color,
			height: size,
			width: size,
			...style
		},
		children: /* @__PURE__ */ jsx(DefaultAvatar$1, {
			className: iconClassName,
			color,
			size: size * iconMultiple,
			style: iconStyle
		})
	});
});
//#endregion
export { DefaultAvatar as default };

//# sourceMappingURL=DefaultAvatar.mjs.map
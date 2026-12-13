"use client";
import { memo } from "react";
import { Flexbox } from "@lobehub/ui";
import { Fragment, jsx, jsxs } from "react/jsx-runtime";
//#region src/features/IconCombine/index.tsx
const IconCombine = memo(({ Icon, style, Text, color, size = 24, spaceMultiple = 1, textMultiple = 1, extra, extraStyle, showText = true, showLogo = true, extraClassName, iconProps, inverse, ...rest }) => {
	const logo = Icon && showLogo && /* @__PURE__ */ jsx(Icon, {
		size,
		...iconProps,
		style: inverse ? {
			marginLeft: size * spaceMultiple,
			...iconProps?.style
		} : {
			marginRight: size * spaceMultiple,
			...iconProps?.style
		}
	});
	const text = showText && Text && /* @__PURE__ */ jsx(Text, { size: size * textMultiple });
	return /* @__PURE__ */ jsxs(Flexbox, {
		horizontal: true,
		align: "center",
		flex: "none",
		justify: "flex-start",
		style: {
			color,
			...style
		},
		...rest,
		children: [inverse ? /* @__PURE__ */ jsxs(Fragment, { children: [text, logo] }) : /* @__PURE__ */ jsxs(Fragment, { children: [logo, text] }), extra && /* @__PURE__ */ jsx("span", {
			className: extraClassName,
			style: {
				fontSize: size * textMultiple * .95,
				lineHeight: 1,
				...extraStyle
			},
			children: extra
		})]
	});
});
//#endregion
export { IconCombine as default };

//# sourceMappingURL=index.mjs.map
"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Kwaipilot/components/Mono.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	return /* @__PURE__ */ jsxs("svg", {
		fill: "currentColor",
		fillRule: "evenodd",
		height: size,
		style: {
			flex: "none",
			lineHeight: 1,
			...style
		},
		viewBox: "0 0 24 24",
		width: size,
		xmlns: "http://www.w3.org/2000/svg",
		...rest,
		children: [/* @__PURE__ */ jsx("title", { children: TITLE }), /* @__PURE__ */ jsx("path", {
			clipRule: "evenodd",
			d: "M11.765.03C5.327.03.108 5.25.108 11.686c0 3.514 1.556 6.665 4.015 8.804L9.89 8.665h6.451L9.31 23.083c.807.173 1.63.26 2.455.26 6.438 0 11.657-5.22 11.657-11.658S18.202.028 11.765.028V.03z"
		})]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
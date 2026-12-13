"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/IoNet/components/Mono.tsx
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
		children: [/* @__PURE__ */ jsx("title", { children: TITLE }), /* @__PURE__ */ jsx("path", { d: "M22.117 6.31a1.1 1.1 0 0 0-.781-.31H7.607c-.297 0-.572.118-.781.31L5.273 7.822a1.05 1.05 0 0 0-.319.761v.632h15.743v4.822H24V8.582c0-.29-.121-.557-.32-.76L22.129 6.31zm-13.86 9.333V10.82H4.954v5.454c0 .29.121.557.32.76l1.552 1.511c.209.204.484.311.781.311h13.74c.297 0 .572-.118.781-.31l1.553-1.511c.209-.204.319-.472.319-.761v-.632zM0 16.275c0 .29.121.557.32.76l1.552 1.511c.209.204.484.311.781.311h.65v-8.036H0zM1.872 6.31.319 7.822a1.04 1.04 0 0 0-.319.76v.632h3.303V6h-.65c-.297 0-.572.118-.781.31" })]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
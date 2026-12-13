"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Apertis/components/Mono.tsx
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
		children: [
			/* @__PURE__ */ jsx("title", { children: TITLE }),
			/* @__PURE__ */ jsxs("g", {
				opacity: ".45",
				children: [/* @__PURE__ */ jsx("path", { d: "M3.474 24l3.943-8.21H9.34L3.474 24z" }), /* @__PURE__ */ jsx("path", { d: "M24 24h-4.895l-3.882-8.362 1.356-3.164H9.01L15 0l9 24z" })]
			}),
			/* @__PURE__ */ jsx("path", { d: "M15.743 12.474H7.737l-1.263 3.315L0 24 10.737 0l5.006 12.474z" }),
			/* @__PURE__ */ jsx("path", { d: "M16.146 13.48L20.369 24h-5.21l-3.473-8.21h3.473l.989-2.31z" })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Vllm/components/Mono.tsx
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
			/* @__PURE__ */ jsx("path", { d: "M0 4.973h9.324V23L0 4.973z" }),
			/* @__PURE__ */ jsx("path", { d: "M13.986 4.351L22.378 0l-6.216 23H9.324l4.662-18.649z" })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
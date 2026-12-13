"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/RSSHub/components/Mono.tsx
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
			/* @__PURE__ */ jsx("rect", {
				fillOpacity: ".33",
				height: "22",
				rx: "7",
				width: "22",
				x: "1",
				y: "1"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M1.13 6.646C1.046 7.084 1 7.536 1 8v8a7 7 0 007 7h8a7.04 7.04 0 001.354-.13A12.154 12.154 0 0018.5 17.7c0-6.738-5.462-12.2-12.2-12.2-1.848 0-3.6.41-5.17 1.146z",
				fillOpacity: ".33"
			}),
			/* @__PURE__ */ jsx("circle", {
				cx: "6.25",
				cy: "17.75",
				r: "4.55"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Zeabur/components/Color.tsx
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
			/* @__PURE__ */ jsx("path", { d: "M9.325 15.022h14.672V22H0v-6.978h6.746l9.29-5.044H0V3h23.997v6.978z" }),
			/* @__PURE__ */ jsx("path", {
				d: "M.001 3h15.954v6.978H.001z",
				fill: "#6300FF"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M9.4 15.022H24V22H9.4z",
				fill: "#F40"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
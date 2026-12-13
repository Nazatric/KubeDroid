"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Dalle/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	return /* @__PURE__ */ jsxs("svg", {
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
			/* @__PURE__ */ jsx("path", {
				d: "M0 10h4.8v5H0z",
				fill: "#FFFF67"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M4.8 10h4.8v5H4.8z",
				fill: "#43FFFF"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M9.6 10h4.8v5H9.6z",
				fill: "#51DA4B"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M14.4 10h4.8v5h-4.8z",
				fill: "#FF6E3D"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M19.2 10H24v5h-4.8z",
				fill: "#3C46FF"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
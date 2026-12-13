"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Dalle/components/Mono.tsx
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
			/* @__PURE__ */ jsx("path", {
				d: "M0 10h4.8v5H0z",
				opacity: ".08"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M4.8 10h4.8v5H4.8z",
				opacity: ".2"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M9.6 10h4.8v5H9.6z",
				opacity: ".3"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M14.4 10h4.8v5h-4.8z",
				opacity: ".5"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M19.2 10H24v5h-4.8z",
				opacity: ".6"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
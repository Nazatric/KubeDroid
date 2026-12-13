"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Microsoft/components/Color.tsx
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
				d: "M11.49 2H2v9.492h9.492V2h-.002z",
				fill: "#F25022"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M22 2h-9.492v9.492H22V2z",
				fill: "#7FBA00"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M11.49 12.508H2V22h9.492v-9.492h-.002z",
				fill: "#00A4EF"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M22 12.508h-9.492V22H22v-9.492z",
				fill: "#FFB900"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
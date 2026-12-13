"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Baichuan/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const { id, fill } = useFillId(TITLE);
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
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsxs("linearGradient", {
				id,
				x1: "17.764%",
				x2: "100%",
				y1: "8.678%",
				y2: "91.322%",
				children: [/* @__PURE__ */ jsx("stop", {
					offset: "0%",
					stopColor: "#FEC13E"
				}), /* @__PURE__ */ jsx("stop", {
					offset: "100%",
					stopColor: "#FF6933"
				})]
			}) }),
			/* @__PURE__ */ jsx("path", {
				d: "M7.333 2h-3.2l-2 4.333V17.8L0 22h5.2l2.028-4.2L7.333 2zm7.334 0h-5.2v20h5.2V2zM16.8 7.733H22V22h-5.2V7.733zM22 2h-5.2v4.133H22V2z",
				fill,
				fillRule: "nonzero"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
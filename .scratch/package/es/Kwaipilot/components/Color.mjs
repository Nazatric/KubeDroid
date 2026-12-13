"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Kwaipilot/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const [a, b] = useFillIds(TITLE, 2);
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
				d: "M11.765.03C5.327.03.108 5.25.108 11.686c0 3.514 1.556 6.665 4.015 8.804L9.89 8.665h6.451L9.31 23.083c.807.173 1.63.26 2.455.26 6.438 0 11.657-5.22 11.657-11.658S18.202.028 11.765.028V.03z",
				fill: a.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M4.123 20.489l6.362-13.046c.017-.036.035-.073.055-.11l.086-.18h.005a6.697 6.697 0 015.913-3.551c2.784 0 5.171 1.7 6.184 4.116-1.622-4.485-5.92-7.69-10.963-7.69C5.327.028.108 5.247.108 11.685c0 3.514 1.556 6.666 4.015 8.804z",
				fill: b.fill
			}),
			/* @__PURE__ */ jsxs("defs", { children: [/* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id: a.id,
				x1: "13.469",
				x2: "12.557",
				y1: "4.823",
				y2: "21.302",
				children: [/* @__PURE__ */ jsx("stop", {
					offset: ".313",
					stopColor: "#9EC0E0"
				}), /* @__PURE__ */ jsx("stop", {
					offset: "1",
					stopColor: "#fff"
				})]
			}), /* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id: b.id,
				x1: "13.739",
				x2: "5.647",
				y1: "4.229",
				y2: "17.386",
				children: [/* @__PURE__ */ jsx("stop", { stopColor: "#fff" }), /* @__PURE__ */ jsx("stop", {
					offset: "1",
					stopColor: "#BCD5EC"
				})]
			})] })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/PixVerse/components/Color.tsx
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
				d: "M10.998 23.837L5 21.015V5.569c0-.733.32-1.547.84-2.065l1.386-1.387 6.064 19.729c.426 1.377-.987 2.605-2.292 1.991z",
				fill: a.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M19.36 8.43L12.517.905A2.765 2.765 0 008.517.81L5.84 3.504c-.511.584-.803 1.198-.803 1.93V20.88l13.699-8.219a2.765 2.765 0 00.623-4.23",
				fill: b.fill
			}),
			/* @__PURE__ */ jsxs("defs", { children: [/* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id: a.id,
				x1: "-5.894",
				x2: "13.185",
				y1: "5.53",
				y2: "23.781",
				children: [
					/* @__PURE__ */ jsx("stop", { stopColor: "#FE9E58" }),
					/* @__PURE__ */ jsx("stop", {
						offset: ".396",
						stopColor: "#E470EC"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#442FBA"
					})
				]
			}), /* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id: b.id,
				x1: "15.931",
				x2: "-3.149",
				y1: "5.396",
				y2: "23.647",
				children: [
					/* @__PURE__ */ jsx("stop", { stopColor: "#FFA052" }),
					/* @__PURE__ */ jsx("stop", {
						offset: ".396",
						stopColor: "#E36CFA",
						stopOpacity: ".8"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#442FBA",
						stopOpacity: ".7"
					})
				]
			})] })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
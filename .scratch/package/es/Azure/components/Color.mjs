"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Azure/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const [a, b, c] = useFillIds(TITLE, 3);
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
				d: "M7.242 1.613A1.11 1.11 0 018.295.857h6.977L8.03 22.316a1.11 1.11 0 01-1.052.755h-5.43a1.11 1.11 0 01-1.053-1.466L7.242 1.613z",
				fill: a.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M18.397 15.296H7.4a.51.51 0 00-.347.882l7.066 6.595c.206.192.477.298.758.298h6.226l-2.706-7.775z",
				fill: "#0078D4"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M15.272.857H7.497L0 23.071h7.775l1.596-4.73 5.068 4.73h6.665l-2.707-7.775h-7.998L15.272.857z",
				fill: b.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M17.193 1.613a1.11 1.11 0 00-1.052-.756h-7.81.035c.477 0 .9.304 1.052.756l6.748 19.992a1.11 1.11 0 01-1.052 1.466h-.12 7.895a1.11 1.11 0 001.052-1.466L17.193 1.613z",
				fill: c.fill
			}),
			/* @__PURE__ */ jsxs("defs", { children: [
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: a.id,
					x1: "8.247",
					x2: "1.002",
					y1: "1.626",
					y2: "23.03",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#114A8B" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#0669BC"
					})]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: b.id,
					x1: "14.042",
					x2: "12.324",
					y1: "15.302",
					y2: "15.888",
					children: [
						/* @__PURE__ */ jsx("stop", { stopOpacity: ".3" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".071",
							stopOpacity: ".2"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".321",
							stopOpacity: ".1"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".623",
							stopOpacity: ".05"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopOpacity: "0"
						})
					]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: c.id,
					x1: "12.841",
					x2: "20.793",
					y1: "1.626",
					y2: "22.814",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#3CCBF4" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#2892DF"
					})]
				})
			] })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
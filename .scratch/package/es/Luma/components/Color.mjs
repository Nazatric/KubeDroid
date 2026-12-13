"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Luma/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const [a, b, c, d, e] = useFillIds(TITLE, 5);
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
				d: "M2 5.999L12.392 0v24L2 18V5.999z",
				fill: "#000"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12.392 24L2 18l10.392-6 10.393 6-10.393 6z",
				fill: a.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12.392 24L2 18l10.392-6 10.393 6-10.393 6z",
				fill: b.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M2 5.999L12.392 0v24L2 18V5.999z",
				fill: c.fill,
				style: { mixBlendMode: "screen" }
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12.392 24L2 18l10.392-6 10.393 6-10.393 6z",
				fill: d.fill,
				style: { mixBlendMode: "overlay" }
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M2 5.999L12.392 0v24L2 18V5.999z",
				fill: e.fill,
				style: { mixBlendMode: "overlay" }
			}),
			/* @__PURE__ */ jsxs("defs", { children: [
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: a.id,
					x1: "2",
					x2: "22.785",
					y1: "18",
					y2: "18",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#00A" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#A78DFF"
					})]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: b.id,
					x1: "2",
					x2: "22.785",
					y1: "18",
					y2: "18",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#00A" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#A78DFF"
					})]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: c.id,
					x1: "13.748",
					x2: "4.672",
					y1: "22.642",
					y2: "3.745",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#004EFF" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#0FF"
					})]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: d.id,
					x1: "2",
					x2: "22.785",
					y1: "18",
					y2: "18",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#00A" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#A78DFF"
					})]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: e.id,
					x1: "13.748",
					x2: "4.672",
					y1: "22.642",
					y2: "3.745",
					children: [/* @__PURE__ */ jsx("stop", { stopColor: "#004EFF" }), /* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#0FF"
					})]
				})
			] })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
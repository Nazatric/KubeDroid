"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Apertis/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const [a, b, c, d] = useFillIds(TITLE, 4);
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
			/* @__PURE__ */ jsxs("g", {
				opacity: ".45",
				children: [/* @__PURE__ */ jsx("path", {
					d: "M3.474 24l3.943-8.21H9.34L3.474 24z",
					fill: a.fill
				}), /* @__PURE__ */ jsx("path", {
					d: "M24 24h-4.895l-3.882-8.362 1.356-3.164H9.01L15 0l9 24z",
					fill: b.fill
				})]
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M15.743 12.474H7.737l-1.263 3.315L0 24 10.737 0l5.006 12.474z",
				fill: c.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M16.146 13.48L20.369 24h-5.21l-3.473-8.21h3.473l.989-2.31z",
				fill: d.fill
			}),
			/* @__PURE__ */ jsxs("defs", { children: [
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: a.id,
					x1: "12",
					x2: "12",
					y1: "0",
					y2: "24",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#14B8A6" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".5",
							stopColor: "#0D7D72"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#044F47"
						})
					]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: b.id,
					x1: "12",
					x2: "12",
					y1: "0",
					y2: "24",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#14B8A6" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".5",
							stopColor: "#0D7D72"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#044F47"
						})
					]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: c.id,
					x1: "0",
					x2: "0",
					y1: "0",
					y2: "24",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#5EEAD4" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".25",
							stopColor: "#2DD4BF"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".65",
							stopColor: "#0D9488"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#0A7A6F"
						})
					]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: d.id,
					x1: "0",
					x2: "0",
					y1: "0",
					y2: "24",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#5EEAD4" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".25",
							stopColor: "#2DD4BF"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".65",
							stopColor: "#0D9488"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#0A7A6F"
						})
					]
				})
			] })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
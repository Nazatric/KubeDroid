"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Make/components/Color.tsx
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
				d: "M6.989 4.036L.062 17.818a.577.577 0 00.257.774l3.733 1.876a.577.577 0 00.775-.256L11.753 6.43a.577.577 0 00-.257-.775L7.763 3.78a.575.575 0 00-.774.257z",
				fill: a.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M19.245 3.832h4.179c.318 0 .577.26.577.577v15.425a.578.578 0 01-.577.578h-4.179a.578.578 0 01-.577-.578V4.41c0-.318.259-.577.577-.577z",
				fill: b.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12.815 4.085L9.85 19.108a.576.576 0 00.453.677l4.095.826c.314.063.62-.14.681-.454l2.964-15.022a.577.577 0 00-.453-.677l-4.096-.827a.577.577 0 00-.68.454z",
				fill: c.fill
			}),
			/* @__PURE__ */ jsxs("defs", { children: [
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: a.id,
					x1: "1.5",
					x2: "12",
					y1: "19.5",
					y2: "0",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#F0F" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".17",
							stopColor: "#E90CF9"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".54",
							stopColor: "#C023ED"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".73",
							stopColor: "#B02DE9"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#B02DE9"
						})
					]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: b.id,
					x1: "0",
					x2: "24",
					y1: "24",
					y2: "0",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#B02DE9" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".02",
							stopColor: "#B02DE9"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".8",
							stopColor: "#6D00CC"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#6D00CC"
						})
					]
				}),
				/* @__PURE__ */ jsxs("linearGradient", {
					gradientUnits: "userSpaceOnUse",
					id: c.id,
					x1: "0",
					x2: "24",
					y1: "24",
					y2: "0",
					children: [
						/* @__PURE__ */ jsx("stop", { stopColor: "#F0F" }),
						/* @__PURE__ */ jsx("stop", {
							offset: ".02",
							stopColor: "#F0F"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".09",
							stopColor: "#E90CF9"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".23",
							stopColor: "#C023ED"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".3",
							stopColor: "#B02DE9"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".42",
							stopColor: "#A42BE3"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".63",
							stopColor: "#8626D5"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: ".85",
							stopColor: "#6021C3"
						}),
						/* @__PURE__ */ jsx("stop", {
							offset: "1",
							stopColor: "#6021C3"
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
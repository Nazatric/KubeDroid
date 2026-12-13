"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Monica/components/Color.tsx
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
			/* @__PURE__ */ jsx("circle", {
				cx: "12",
				cy: "12",
				fill,
				r: "12"
			}),
			/* @__PURE__ */ jsx("ellipse", {
				cx: "12",
				cy: "12",
				fill: "#fff",
				rx: "9.75",
				ry: "8.438"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M16.207 10.195a.96.96 0 111.357 1.357l-1.114 1.114 1.473.85a.96.96 0 11-.96 1.662l-2.444-1.411a1.003 1.003 0 01-.072-.046.962.962 0 01-.236-1.53l1.996-1.996zM7.688 9.937a1.5 1.5 0 00-1.5 1.5v2.25a1.5 1.5 0 003 0v-2.25a1.5 1.5 0 00-1.5-1.5z",
				fill: "#1E1E1E"
			}),
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id,
				x1: "0",
				x2: "24",
				y1: "12.281",
				y2: "12.281",
				children: [
					/* @__PURE__ */ jsx("stop", { stopColor: "#A83FE0" }),
					/* @__PURE__ */ jsx("stop", {
						offset: ".477",
						stopColor: "#515FFB"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "1",
						stopColor: "#2BB5DD"
					})
				]
			}) })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
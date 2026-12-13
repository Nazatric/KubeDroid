"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/EmpirioLabs/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const { id, fill } = useFillId(TITLE);
	return /* @__PURE__ */ jsxs("svg", {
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
				d: "M11.61 0.0L1.65 6.26L1.65 17.79L12.05 24.0L21.56 18.18L19.74 16.8L12.37 21.39L12.32 15.25L10.52 16.21L10.5 20.77L4.63 17.17L22.35 6.36ZM3.57 7.42L10.23 11.53L3.6 15.57ZM11.68 2.51L18.31 6.63L12.1 10.37L5.47 6.51Z",
				fill
			}),
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsxs("linearGradient", {
				id,
				x1: "50%",
				x2: "60%",
				y1: "0%",
				y2: "100%",
				children: [
					/* @__PURE__ */ jsx("stop", {
						offset: "0%",
						stopColor: "#7AD7F2"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "48%",
						stopColor: "#1186F5"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "100%",
						stopColor: "#0A2E8C"
					})
				]
			}) })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
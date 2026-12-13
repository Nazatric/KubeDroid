"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/AMDRadeonCloud/components/Color.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	const { fill, id } = useFillId(TITLE);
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
			/* @__PURE__ */ jsx("g", {
				clipPath: fill,
				children: /* @__PURE__ */ jsx("path", {
					clipRule: "evenodd",
					d: "m.197 0 6.538 6.539h10.719v10.717L24 23.795V0zm6.53 7.85L0 14.57V24h9.419l6.726-6.736H6.727z",
					fill: "#ed1c24",
					fillRule: "evenodd"
				})
			}),
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsx("clipPath", {
				id,
				children: /* @__PURE__ */ jsx("path", {
					d: "M0 0h24v24H0z",
					fill: "#fff"
				})
			}) })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
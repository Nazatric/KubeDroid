"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/DreamMachine/components/Mono.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	return /* @__PURE__ */ jsxs("svg", {
		fill: "currentColor",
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
				d: "M12.393 24L2 17.998l10.393-6 10.392 6-10.393 6z",
				fillOpacity: ".66"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M2 5.999L12.393 0v24L2 18V5.999z",
				fillOpacity: ".66"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
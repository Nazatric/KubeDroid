"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/LobeHub/components/Morden.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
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
		children: [/* @__PURE__ */ jsx("title", { children: TITLE }), /* @__PURE__ */ jsx("image", {
			height: "24",
			href: "https://registry.npmmirror.com/@lobehub/assets-logo/1.0.0/files/assets/logo-3d.webp",
			width: "24"
		})]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Morden.mjs.map
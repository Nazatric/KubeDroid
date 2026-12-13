"use client";
import { useFillIds } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Higress/components/Color.tsx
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
				d: "M11.853 15.257c-.318.069-.648.101-.99.101H7.933a7.89 7.89 0 01-4.072-1.132 8.15 8.15 0 01-.616-.406 8.033 8.033 0 01-2.541-3.154c-.1-.23-.19-.46-.274-.7a8.007 8.007 0 01-.407-2.522V1H3.27v6.444c0 .153.004.298.025.443.016.214.048.415.1.616a4.681 4.681 0 002.223 2.985 4.667 4.667 0 002.296.616h.024a4.043 4.043 0 013.919 3.153h-.004z",
				fill: a.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M3.246 14.557v8.039H0v-12.24c.105.39.274.834.362 1.007a8.474 8.474 0 002.884 3.198v-.004z",
				fill: "#1E8CFE"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M15.824 16.151v6.445h-3.246V16.15a3.26 3.26 0 00-.024-.447 4.683 4.683 0 00-2.32-3.6 4.706 4.706 0 00-2.3-.616H7.91a4.047 4.047 0 01-3.919-3.146c.318-.068.649-.1.991-.1H7.91a7.89 7.89 0 014.072 1.131c.213.125.419.262.616.407a7.959 7.959 0 012.537 3.154 7.849 7.849 0 01.689 3.218z",
				fill: b.fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M19.904 3.868c0-.552.201-1.027.6-1.426.399-.403.882-.6 1.442-.6.56 0 1.055.201 1.454.6.403.39.6.874.6 1.442s-.201 1.055-.6 1.454c-.39.402-.87.6-1.442.6a1.979 1.979 0 01-1.454-.6c-.403-.403-.6-.89-.6-1.47zm3.73 5.107v13.62h-3.36V8.972h3.36v.004z",
				fill: "#0418FF"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12.578 9.039V1h3.246v12.24a6.393 6.393 0 00-.362-1.007 8.474 8.474 0 00-2.884-3.198v.004z",
				fill: "#1E8CFE"
			}),
			/* @__PURE__ */ jsxs("defs", { children: [/* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id: a.id,
				x1: ".024",
				x2: "11.853",
				y1: "8.177",
				y2: "8.177",
				children: [/* @__PURE__ */ jsx("stop", { stopColor: "#0418FF" }), /* @__PURE__ */ jsx("stop", {
					offset: "1",
					stopColor: "#1E8CFE"
				})]
			}), /* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id: b.id,
				x1: "15.824",
				x2: "3.991",
				y1: "15.418",
				y2: "15.418",
				children: [/* @__PURE__ */ jsx("stop", { stopColor: "#0418FF" }), /* @__PURE__ */ jsx("stop", {
					offset: "1",
					stopColor: "#1E8CFE"
				})]
			})] })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
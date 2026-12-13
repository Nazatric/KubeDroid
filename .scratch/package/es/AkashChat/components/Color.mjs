"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/AkashChat/components/Color.tsx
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
			/* @__PURE__ */ jsx("path", {
				d: "M15.902 14.836l3.93 6.914h-7.934L7.93 14.836h7.972z",
				fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M19.828 21.754l3.96-6.918L15.86 1H7.93l11.898 20.754z",
				fill: "#FF414C"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M3.965 7.914h7.93L3.969 21.75 0 14.836l3.965-6.922z",
				fill: "#FF414C"
			}),
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsxs("linearGradient", {
				gradientUnits: "userSpaceOnUse",
				id,
				x1: "13.877",
				x2: "18.518",
				y1: "19.997",
				y2: "14.799",
				children: [/* @__PURE__ */ jsx("stop", { stopColor: "#FF414C" }), /* @__PURE__ */ jsx("stop", {
					offset: "1",
					stopColor: "#FF414C",
					stopOpacity: "0"
				})]
			}) })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
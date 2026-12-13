"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/AskVerdict/components/Color.tsx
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
			/* @__PURE__ */ jsx("path", {
				d: "M12 3.42L4.5 7.97 12 12.47Z",
				fill,
				fillOpacity: "0.7"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12 3.42L19.5 7.97 12 12.47Z",
				fill
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12 6.56L14.48 8.95 13.08 8.95 12 7.73 10.83 8.95 9.42 8.95Z",
				fill: "#0a0800",
				fillOpacity: "0.52"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M4.5 13.88L12 16.83 19.5 13.88 19.5 15.61 12 18.56 4.5 15.61Z",
				fill,
				fillOpacity: "0.82"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M5.3 16.83L12 19.55 18.7 16.83 18.7 18.38 12 20.77 5.3 18.38Z",
				fill,
				fillOpacity: "0.62"
			}),
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsxs("linearGradient", {
				id,
				x1: "50%",
				x2: "50%",
				y1: "0%",
				y2: "100%",
				children: [
					/* @__PURE__ */ jsx("stop", {
						offset: "0%",
						stopColor: "#FAD460"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "45%",
						stopColor: "#E8A317"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: "100%",
						stopColor: "#B8751A"
					})
				]
			}) })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
"use client";
import { useFillId } from "../../hooks/useFillId.mjs";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/Lovable/components/Color.tsx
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
				clipRule: "evenodd",
				d: "M7.082 0c3.91 0 7.081 3.179 7.081 7.1v2.7h2.357c3.91 0 7.082 3.178 7.082 7.1 0 3.923-3.17 7.1-7.082 7.1H0V7.1C0 3.18 3.17 0 7.082 0z",
				fill,
				fillRule: "evenodd"
			}),
			/* @__PURE__ */ jsx("defs", { children: /* @__PURE__ */ jsxs("radialGradient", {
				cx: "0",
				cy: "0",
				gradientTransform: "matrix(-1 22.49999 -30.45394 -1.3535 14 3)",
				gradientUnits: "userSpaceOnUse",
				id,
				r: "1",
				children: [
					/* @__PURE__ */ jsx("stop", {
						offset: ".25",
						stopColor: "#FE7B02"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: ".433",
						stopColor: "#FE4230"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: ".548",
						stopColor: "#FE529A"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: ".654",
						stopColor: "#DD67EE"
					}),
					/* @__PURE__ */ jsx("stop", {
						offset: ".95",
						stopColor: "#4B73FF"
					})
				]
			}) })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Color.mjs.map
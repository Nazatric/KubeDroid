"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/AkashChat/components/Mono.tsx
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
				clipRule: "evenodd",
				d: "M15.902 14.836l3.93 6.914h-7.934L7.93 14.836h7.972z"
			}),
			/* @__PURE__ */ jsx("path", {
				clipRule: "evenodd",
				d: "M19.828 21.754l3.96-6.918L15.86 1H7.93l11.898 20.754z"
			}),
			/* @__PURE__ */ jsx("path", {
				clipRule: "evenodd",
				d: "M3.965 7.914h7.93L3.969 21.75 0 14.836l3.965-6.922z"
			})
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
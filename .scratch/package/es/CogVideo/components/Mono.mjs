"use client";
import Icon$1 from "./Color.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/CogVideo/components/Mono.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	return /* @__PURE__ */ jsx(Icon$1, {
		size,
		style: {
			filter: "grayscale(100%)",
			...style
		},
		...rest
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Mono.mjs.map
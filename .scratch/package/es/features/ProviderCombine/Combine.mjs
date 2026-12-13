import { memo } from "react";
import { Divider, Flexbox } from "@lobehub/ui";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/features/ProviderCombine/Combine.tsx
const Combine = memo(({ left, right, size = 24, ...rest }) => {
	return /* @__PURE__ */ jsxs(Flexbox, {
		horizontal: true,
		align: "center",
		flex: "none",
		gap: size / 3,
		...rest,
		children: [
			left,
			/* @__PURE__ */ jsx(Divider, {
				orientation: "vertical",
				style: {
					marginBlock: 0,
					marginInline: size / 6
				}
			}),
			right
		]
	});
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
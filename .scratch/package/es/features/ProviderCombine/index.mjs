"use client";
import { providerMappings } from "../providerConfig.mjs";
import DefaultIcon from "../ProviderIcon/DefaultIcon.mjs";
import { memo, useMemo } from "react";
import { Flexbox } from "@lobehub/ui";
import { jsx } from "react/jsx-runtime";
//#region src/features/ProviderCombine/index.tsx
const ProviderCombine = memo(({ provider: originProvider, size = 12, type = "color", ...rest }) => {
	const Render = useMemo(() => {
		if (!originProvider) return;
		const provider = originProvider.toLowerCase();
		for (const item of providerMappings) if (item.keywords.some((keyword) => keyword.toLowerCase() === provider)) return item;
	}, [originProvider]);
	const iconProps = {
		size: size * (Render?.combineMultiple || 1),
		type,
		...Render?.props
	};
	const icon = Render?.Combine ? /* @__PURE__ */ jsx(Render.Combine, { ...iconProps }) : Render?.Icon?.Combine ? /* @__PURE__ */ jsx(Render.Icon.Combine, { ...iconProps }) : Render?.Icon?.Text ? /* @__PURE__ */ jsx(Render.Icon.Text, { ...iconProps }) : /* @__PURE__ */ jsx(DefaultIcon, { size });
	return /* @__PURE__ */ jsx(Flexbox, {
		horizontal: true,
		align: "center",
		flex: "none",
		height: size * 1.5,
		width: "fit-content",
		...rest,
		children: icon
	});
});
ProviderCombine.displayName = "ProviderCombine";
//#endregion
export { ProviderCombine as default };

//# sourceMappingURL=index.mjs.map
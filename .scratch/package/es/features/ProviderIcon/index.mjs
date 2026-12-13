"use client";
import "../providerEnum.mjs";
import { providerMappings } from "../providerConfig.mjs";
import DefaultIcon from "./DefaultIcon.mjs";
import DefaultAvatar from "./DefaultAvatar.mjs";
import { memo, useMemo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/features/ProviderIcon/index.tsx
const ProviderIcon = memo(({ provider: originProvider, size = 12, type = "avatar", forceMono, shape, ...rest }) => {
	const Render = useMemo(() => {
		if (!originProvider) return;
		const provider = originProvider.toLowerCase();
		for (const item of providerMappings) if (item.keywords.some((keyword) => keyword.toLowerCase() === provider)) return item;
	}, [originProvider]);
	const props = {
		size,
		...Render?.props,
		...rest
	};
	switch (type) {
		case "avatar":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultAvatar, {
				shape,
				...props
			});
			return /* @__PURE__ */ jsx(Render.Icon.Avatar, {
				shape,
				...props
			});
		case "mono":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultIcon, { ...props });
			if (!forceMono && originProvider === "lobehub") return /* @__PURE__ */ jsx(Render.Icon.Color, { ...props });
			return /* @__PURE__ */ jsx(Render.Icon, { ...props });
		case "color":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultIcon, { ...props });
			return Render.Icon?.Color ? /* @__PURE__ */ jsx(Render.Icon.Color, { ...props }) : /* @__PURE__ */ jsx(Render.Icon, { ...props });
		case "combine":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultIcon, { ...props });
			return Render.Icon?.Combine ? /* @__PURE__ */ jsx(Render.Icon.Combine, {
				type: "mono",
				...props
			}) : Render.Icon?.Brand ? /* @__PURE__ */ jsx(Render.Icon.Brand, { ...props }) : Render.Icon?.Text ? /* @__PURE__ */ jsx(Render.Icon.Text, { ...props }) : /* @__PURE__ */ jsx(Render.Icon, { ...props });
		case "combine-color":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultIcon, { ...props });
			return Render.Icon?.Combine ? /* @__PURE__ */ jsx(Render.Icon.Combine, {
				type: "color",
				...props
			}) : Render.Icon?.BrandColor ? /* @__PURE__ */ jsx(Render.Icon.BrandColor, { ...props }) : Render.Icon?.Text ? /* @__PURE__ */ jsx(Render.Icon.Text, { ...props }) : /* @__PURE__ */ jsx(Render.Icon, { ...props });
		default: return /* @__PURE__ */ jsx(DefaultIcon, { ...props });
	}
});
ProviderIcon.displayName = "ProviderIcon";
//#endregion
export { ProviderIcon as default };

//# sourceMappingURL=index.mjs.map
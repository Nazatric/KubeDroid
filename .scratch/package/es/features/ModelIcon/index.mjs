"use client";
import { modelMappings } from "../modelConfig.mjs";
import DefaultAvatar from "./DefaultIcon.mjs";
import DefaultAvatar$1 from "./DefaultAvatar.mjs";
import { memo, useMemo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/features/ModelIcon/index.tsx
const ModelIcon = memo(({ model: originModel, size = 12, type = "avatar", shape, ...rest }) => {
	const Render = useMemo(() => {
		if (!originModel) return;
		const model = originModel.toLowerCase();
		for (const item of modelMappings) if (item.keywords.some((keyword) => new RegExp(keyword, "i").test(model))) return item;
	}, [originModel]);
	const props = {
		size,
		...Render?.props,
		...rest
	};
	switch (type) {
		case "avatar":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultAvatar$1, {
				shape,
				...props
			});
			return /* @__PURE__ */ jsx(Render.Icon.Avatar, {
				shape,
				...props
			});
		case "mono":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultAvatar, { ...props });
			return /* @__PURE__ */ jsx(Render.Icon, { ...props });
		case "color":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultAvatar, { ...props });
			return Render.Icon?.Color ? /* @__PURE__ */ jsx(Render.Icon.Color, { ...props }) : /* @__PURE__ */ jsx(Render.Icon, { ...props });
		case "combine":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultAvatar, { ...props });
			return Render.Icon?.Combine ? /* @__PURE__ */ jsx(Render.Icon.Combine, {
				type: "mono",
				...props
			}) : Render.Icon?.Brand ? /* @__PURE__ */ jsx(Render.Icon.Brand, { ...props }) : Render.Icon?.Text ? /* @__PURE__ */ jsx(Render.Icon.Text, { ...props }) : /* @__PURE__ */ jsx(Render.Icon, { ...props });
		case "combine-color":
			if (!Render?.Icon) return /* @__PURE__ */ jsx(DefaultAvatar, { ...props });
			return Render.Icon?.Combine ? /* @__PURE__ */ jsx(Render.Icon.Combine, {
				type: "color",
				...props
			}) : Render.Icon?.BrandColor ? /* @__PURE__ */ jsx(Render.Icon.BrandColor, { ...props }) : Render.Icon?.Text ? /* @__PURE__ */ jsx(Render.Icon.Text, { ...props }) : /* @__PURE__ */ jsx(Render.Icon, { ...props });
		default: return /* @__PURE__ */ jsx(DefaultAvatar, { ...props });
	}
});
ModelIcon.displayName = "ModelIcon";
//#endregion
export { ModelIcon as default };

//# sourceMappingURL=index.mjs.map
"use client";
import { agentMappings } from "../agentConfig.mjs";
import DefaultAvatar from "./DefaultIcon.mjs";
import DefaultAvatar$1 from "./DefaultAvatar.mjs";
import { memo, useMemo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/features/AgentIcon/index.tsx
const AgentIcon = memo(({ agent: originAgent, size = 12, type = "avatar", shape, ...rest }) => {
	const Render = useMemo(() => {
		if (!originAgent) return;
		const model = originAgent.toLowerCase();
		for (const item of agentMappings) if (item.keywords.some((keyword) => new RegExp(keyword, "i").test(model))) return item;
	}, [originAgent]);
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
AgentIcon.displayName = "AgentIcon";
//#endregion
export { AgentIcon as default };

//# sourceMappingURL=index.mjs.map
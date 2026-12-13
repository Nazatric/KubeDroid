import ModelIcon from "../ModelIcon/index.mjs";
import { memo } from "react";
import { Tag } from "@lobehub/ui";
import { jsx } from "react/jsx-runtime";
//#region src/features/ModelTag/index.tsx
const ModelTag = memo(({ type = "mono", model, ...rest }) => /* @__PURE__ */ jsx(Tag, {
	icon: /* @__PURE__ */ jsx(ModelIcon, {
		model,
		type
	}),
	...rest,
	children: model
}));
ModelTag.displayName = "ModelTag";
//#endregion
export { ModelTag as default };

//# sourceMappingURL=index.mjs.map
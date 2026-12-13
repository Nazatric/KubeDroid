import { memo } from "react";
import { Icon, cssVar } from "@lobehub/ui";
import { jsx } from "react/jsx-runtime";
import { Brain } from "lucide-react";
//#region src/features/ModelIcon/DefaultIcon.tsx
const DefaultAvatar = memo(({ color, size = 12, ...rest }) => {
	return /* @__PURE__ */ jsx(Icon, {
		color: color || cssVar.colorTextDescription,
		icon: Brain,
		size,
		...rest
	});
});
//#endregion
export { DefaultAvatar as default };

//# sourceMappingURL=DefaultIcon.mjs.map
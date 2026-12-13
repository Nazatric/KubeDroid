import { memo } from "react";
import { Icon, cssVar } from "@lobehub/ui";
import { jsx } from "react/jsx-runtime";
import { ProviderIcon } from "@lobehub/ui/icons";
//#region src/features/ProviderIcon/DefaultIcon.tsx
const DefaultIcon = memo(({ color, size = 12, ...rest }) => {
	return /* @__PURE__ */ jsx(Icon, {
		color: color || cssVar.colorTextDescription,
		icon: ProviderIcon,
		size,
		...rest
	});
});
//#endregion
export { DefaultIcon as default };

//# sourceMappingURL=DefaultIcon.mjs.map
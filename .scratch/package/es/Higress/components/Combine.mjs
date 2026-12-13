"use client";
import Icon from "./Text.mjs";
import Icon$1 from "./TextColor.mjs";
import { memo } from "react";
import { jsx } from "react/jsx-runtime";
//#region src/Higress/components/Combine.tsx
const Combine = memo(({ type = "mono", ...rest }) => {
	return type === "color" ? /* @__PURE__ */ jsx(Icon$1, { ...rest }) : /* @__PURE__ */ jsx(Icon, { ...rest });
});
//#endregion
export { Combine as default };

//# sourceMappingURL=Combine.mjs.map
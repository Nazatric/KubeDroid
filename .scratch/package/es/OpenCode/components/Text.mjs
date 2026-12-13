"use client";
import { TITLE } from "../style.mjs";
import { memo } from "react";
import { jsx, jsxs } from "react/jsx-runtime";
//#region src/OpenCode/components/Text.tsx
const Icon = memo(({ size = "1em", style, ...rest }) => {
	return /* @__PURE__ */ jsxs("svg", {
		fill: "currentColor",
		fillRule: "evenodd",
		height: size,
		style: {
			flex: "none",
			lineHeight: 1,
			...style
		},
		viewBox: "0 0 138 24",
		xmlns: "http://www.w3.org/2000/svg",
		...rest,
		children: [
			/* @__PURE__ */ jsx("title", { children: TITLE }),
			/* @__PURE__ */ jsx("path", {
				d: "M12.429 17.143H5.57v-6.857h6.858v6.857z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M12.428 6.857H5.571v10.286h6.857V6.857zm3.43 13.715H2.142V3.429h13.714v17.143z",
				fillOpacity: ".75"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M29.571 17.143h-6.857v-6.857h6.857v6.857z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M22.714 17.143h6.858V6.857h-6.858v10.286zM33 20.572H22.714V24h-3.428V3.43H33v17.143z",
				fillOpacity: ".75"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M50.143 13.714v3.429H39.857v-3.429h10.286z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M50.143 13.714H39.857v3.429h10.286v3.429H36.429V3.429h13.714v10.285zm-10.286-3.428h6.857V6.857h-6.857v3.429z",
				fillOpacity: ".75"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M63.857 20.571H57V10.286h6.857V20.57z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M63.857 6.857H57v13.715h-3.429V3.429h10.286v3.428zm3.429 13.715h-3.429V6.857h3.429v13.715z",
				fillOpacity: ".75"
			}),
			/* @__PURE__ */ jsx("path", {
				d: "M84.428 17.143H74.144v-6.857h10.285v6.857z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", { d: "M84.428 6.857H74.144v10.286h10.285v3.429H70.715V3.429H84.43v3.428z" }),
			/* @__PURE__ */ jsx("path", {
				d: "M98.143 17.143h-6.857v-6.857h6.857v6.857z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", { d: "M98.143 6.857h-6.857v10.286h6.857V6.857zm3.428 13.715H87.857V3.429h13.714v17.143z" }),
			/* @__PURE__ */ jsx("path", {
				d: "M115.286 17.143h-6.857v-6.857h6.857v6.857z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", { d: "M115.286 6.857h-6.857v10.286h6.857V6.857zm3.428 13.714H105V3.43h10.286V0h3.428v20.571z" }),
			/* @__PURE__ */ jsx("path", {
				d: "M135.857 13.714v3.429h-10.286v-3.429h10.286z",
				fillOpacity: ".25"
			}),
			/* @__PURE__ */ jsx("path", { d: "M125.571 6.857v3.429h6.858V6.857h-6.858zm10.286 6.857h-10.286v3.429h10.286v3.429h-13.714V3.429h13.714v10.285z" })
		]
	});
});
//#endregion
export { Icon as default };

//# sourceMappingURL=Text.mjs.map
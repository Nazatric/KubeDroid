//#region src/features/getLobeIconCDN/index.tsx
const GITHUB_ICON_CDN = (type) => `https://raw.githubusercontent.com/lobehub/lobe-icons/refs/heads/master/packages/static-${type}`;
const ALIYUN_ICON_CDN = (type) => `https://registry.npmmirror.com/@lobehub/icons-static-${type}/latest/files`;
const UNPKG_ICON_CDN = (type) => `https://unpkg.com/@lobehub/icons-static-${type}@latest`;
const getLobeIconCDN = (id, config) => {
	const { format = "png", isDarkMode = false, type = "color", cdn = "github" } = config || {};
	let baseUrl = "";
	switch (cdn) {
		case "github":
			baseUrl = GITHUB_ICON_CDN(format);
			break;
		case "unpkg":
			baseUrl = UNPKG_ICON_CDN(format);
			break;
		case "aliyun": baseUrl = ALIYUN_ICON_CDN(format);
	}
	if (format === "avatar") return `${baseUrl}/avatars/${id.toLowerCase()}.webp`;
	else {
		const addon = type === "mono" ? "" : `-${type}`;
		switch (format) {
			case "svg": return `${baseUrl}/icons/${id.toLowerCase() + addon}.svg`;
			case "webp": return `${baseUrl}/${isDarkMode ? "dark" : "light"}/${id.toLowerCase() + addon}.webp`;
			default: return `${baseUrl}/${isDarkMode ? "dark" : "light"}/${id.toLowerCase() + addon}.png`;
		}
	}
};
//#endregion
export { getLobeIconCDN };

//# sourceMappingURL=index.mjs.map
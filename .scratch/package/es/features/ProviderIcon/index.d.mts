import { ModelProviderKey } from "../providerEnum.mjs";
import { CSSProperties } from "react";
//#region src/features/ProviderIcon/index.d.ts
export interface ProviderIconProps {
  className?: string;
  forceMono?: boolean;
  provider?: ModelProviderKey | string;
  shape?: 'circle' | 'square';
  size?: number;
  style?: CSSProperties;
  type?: 'avatar' | 'mono' | 'color' | 'combine' | 'combine-color';
}
declare const ProviderIcon: import("react").NamedExoticComponent<ProviderIconProps>;
//#endregion
export { ProviderIcon as default };
//# sourceMappingURL=index.d.mts.map
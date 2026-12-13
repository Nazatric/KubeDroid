import { ModelProviderKey } from "../providerEnum.mjs";
import { FlexboxProps } from "@lobehub/ui";
//#region src/features/ProviderCombine/index.d.ts
export interface ProviderCombineProps extends Omit<FlexboxProps, 'children' | 'horizontal' | 'height' | 'width' | 'align' | 'justify'> {
  provider?: ModelProviderKey | string;
  size?: number;
  type?: 'mono' | 'color';
}
declare const ProviderCombine: import("react").NamedExoticComponent<ProviderCombineProps>;
//#endregion
export { ProviderCombine as default };
//# sourceMappingURL=index.d.mts.map
import { IconType } from "../types/index.mjs";
import { IconAvatarProps } from "./IconAvatar/index.mjs";
import { IconCombineProps } from "./IconCombine/index.mjs";
import { FC } from "react";
import { DivProps } from "@lobehub/ui";
//#region src/features/providerConfig.d.ts
type ProviderIconType = FC<IconType & any> & {
  Avatar: FC<Omit<IconAvatarProps, 'Icon'> & any>;
  Brand?: FC<IconType & any>;
  BrandColor?: FC<IconType & any>;
  Color?: FC<IconType & any>;
  Combine?: FC<Omit<IconCombineProps, 'Icon' | 'Text'> & any>;
  Text?: FC<IconType & any>;
};
export interface ProviderMapping {
  Combine?: FC<DivProps & {
    size: number;
    type: 'color' | 'mono';
  }>;
  combineMultiple?: number;
  Icon: ProviderIconType;
  keywords: string[];
  props?: any;
}
export declare const providerMappings: ProviderMapping[];
//#endregion
export {};
//# sourceMappingURL=providerConfig.d.mts.map
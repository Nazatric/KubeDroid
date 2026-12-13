import { IconType } from "../types/index.mjs";
import { IconAvatarProps } from "./IconAvatar/index.mjs";
import { IconCombineProps } from "./IconCombine/index.mjs";
import { FC } from "react";
//#region src/features/modelConfig.d.ts
type ModelIconType = FC<IconType & any> & {
  Avatar: FC<Omit<IconAvatarProps, 'Icon'> & any>;
  Brand?: FC<IconType & any>;
  BrandColor?: FC<IconType & any>;
  Color?: FC<IconType & any>;
  Combine?: FC<Omit<IconCombineProps, 'Icon' | 'Text'> & any>;
  Text?: FC<IconType & any>;
};
export interface ModelMapping {
  Icon: ModelIconType;
  keywords: string[];
  props?: any;
}
export declare const modelMappings: ModelMapping[];
//#endregion
export {};
//# sourceMappingURL=modelConfig.d.mts.map
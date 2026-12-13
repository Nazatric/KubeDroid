import { IconType } from "../types/index.mjs";
import { IconAvatarProps } from "./IconAvatar/index.mjs";
import { IconCombineProps } from "./IconCombine/index.mjs";
import { FC } from "react";
//#region src/features/agentConfig.d.ts
type AgentIconType = FC<IconType & any> & {
  Avatar: FC<Omit<IconAvatarProps, 'Icon'> & any>;
  Brand?: FC<IconType & any>;
  BrandColor?: FC<IconType & any>;
  Color?: FC<IconType & any>;
  Combine?: FC<Omit<IconCombineProps, 'Icon' | 'Text'> & any>;
  Text?: FC<IconType & any>;
};
export interface AgentMapping {
  Icon: AgentIconType;
  keywords: string[];
  props?: any;
}
export declare const agentMappings: AgentMapping[];
//#endregion
export {};
//# sourceMappingURL=agentConfig.d.mts.map
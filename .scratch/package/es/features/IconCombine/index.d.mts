import { IconType } from "../../types/index.mjs";
import IconAvatar, { IconAvatarProps } from "../IconAvatar/index.mjs";
import { CSSProperties } from "react";
import { FlexboxProps } from "@lobehub/ui";
//#region src/features/IconCombine/index.d.ts
export interface IconCombineProps extends FlexboxProps {
  color?: string;
  extra?: string;
  extraClassName?: string;
  extraStyle?: CSSProperties;
  Icon?: IconType | typeof IconAvatar;
  iconProps?: Partial<IconAvatarProps>;
  inverse?: boolean;
  showLogo?: boolean;
  showText?: boolean;
  size?: number;
  spaceMultiple?: number;
  Text?: IconType;
  textMultiple?: number;
}
declare const IconCombine: import("react").NamedExoticComponent<IconCombineProps>;
//#endregion
export { IconCombine as default };
//# sourceMappingURL=index.d.mts.map
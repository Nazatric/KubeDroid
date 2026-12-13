import { IconType } from "../../types/index.mjs";
import { CSSProperties } from "react";
import { CenterProps } from "@lobehub/ui";
//#region src/features/IconAvatar/index.d.ts
export interface IconAvatarProps extends Omit<CenterProps, 'children'> {
  background?: string;
  color?: string;
  Icon?: IconType;
  iconClassName?: string;
  iconMultiple?: number;
  iconStyle?: CSSProperties;
  shape?: 'circle' | 'square';
  size: number;
}
declare const IconAvatar: import("react").NamedExoticComponent<IconAvatarProps>;
//#endregion
export { IconAvatar as default };
//# sourceMappingURL=index.d.mts.map
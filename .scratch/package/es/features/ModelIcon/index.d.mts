import { CSSProperties } from "react";
//#region src/features/ModelIcon/index.d.ts
export interface ModelIconProps {
  className?: string;
  model?: string;
  shape?: 'circle' | 'square';
  size?: number;
  style?: CSSProperties;
  type?: 'avatar' | 'mono' | 'color' | 'combine' | 'combine-color';
}
declare const ModelIcon: import("react").NamedExoticComponent<ModelIconProps>;
//#endregion
export { ModelIcon as default };
//# sourceMappingURL=index.d.mts.map
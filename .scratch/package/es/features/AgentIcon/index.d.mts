import { CSSProperties } from "react";
//#region src/features/AgentIcon/index.d.ts
export interface AgentIconProps {
  agent?: string;
  className?: string;
  shape?: 'circle' | 'square';
  size?: number;
  style?: CSSProperties;
  type?: 'avatar' | 'mono' | 'color' | 'combine' | 'combine-color';
}
declare const AgentIcon: import("react").NamedExoticComponent<AgentIconProps>;
//#endregion
export { AgentIcon as default };
//# sourceMappingURL=index.d.mts.map
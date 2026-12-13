import { IconCombineProps } from "../../features/IconCombine/index.mjs";
//#region src/AMDRadeonCloud/components/Combine.d.ts
export interface CombineProps extends Omit<IconCombineProps, 'Icon' | 'Text'> {
  type?: 'color' | 'mono';
}
declare const Combine: import("react").NamedExoticComponent<CombineProps>;
//#endregion
export { Combine as default };
//# sourceMappingURL=Combine.d.mts.map
import { TagProps } from "@lobehub/ui";
//#region src/features/ModelTag/index.d.ts
export interface ModelTagProps extends Omit<TagProps, 'icon' | 'children'> {
  model: string;
  type?: 'color' | 'mono';
}
declare const ModelTag: import("react").NamedExoticComponent<ModelTagProps>;
//#endregion
export { ModelTag as default };
//# sourceMappingURL=index.d.mts.map
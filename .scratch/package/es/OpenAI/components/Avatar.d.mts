import { IconAvatarProps } from "../../features/IconAvatar/index.mjs";
//#region src/OpenAI/components/Avatar.d.ts
export interface AvatarProps extends Omit<IconAvatarProps, 'Icon'> {
  type?: 'normal' | 'gpt3' | 'gpt4' | 'gpt5' | 'o1' | 'o3' | 'oss' | 'platform';
}
declare const Avatar: import("react").NamedExoticComponent<AvatarProps>;
//#endregion
export { Avatar as default };
//# sourceMappingURL=Avatar.d.mts.map
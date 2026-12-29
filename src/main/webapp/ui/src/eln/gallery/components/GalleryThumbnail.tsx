import Avatar, { type AvatarProps } from "@mui/material/Avatar";
import { type ReactNode, useState } from "react";

type GalleryThumbnailProps = Pick<AvatarProps, "variant" | "sx"> & {
  src: string;
  fallback: ReactNode;
};

export default function GalleryThumbnail({ src, fallback, variant, sx }: GalleryThumbnailProps) {
  const [failedSrc, setFailedSrc] = useState<string>();
  return (
    <Avatar
      variant={variant}
      sx={[...(Array.isArray(sx) ? sx : [sx ?? {}]), { "@media (forced-colors: active)": { border: "none" } }]}
    >
      {src && failedSrc !== src ? (
        <img
          src={src}
          alt=""
          // biome-ignore lint/a11y/noRedundantRoles: preserve the Gallery thumbnail role
          role="presentation"
          loading="lazy"
          style={{ width: "100%", height: "100%", objectFit: "cover" }}
          onError={() => setFailedSrc(src)}
        />
      ) : (
        fallback
      )}
    </Avatar>
  );
}

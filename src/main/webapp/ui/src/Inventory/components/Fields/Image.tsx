import Alert from "@mui/material/Alert";
import Skeleton from "@mui/material/Skeleton";
import { observer } from "mobx-react-lite";
import type React from "react";
import { useContext } from "react";
import { useTranslation } from "react-i18next";
import ImageField from "../../../components/Inputs/ImageField";
import SearchContext from "../../../stores/contexts/Search";
import type { HasEditableFields } from "../../../stores/definitions/Editable";
import InventoryBaseRecord from "../../../stores/models/InventoryBaseRecord";
import InventoryBaseRecordCollection from "../../../stores/models/InventoryBaseRecordCollection";
import { capImageAt1MB } from "../../../util/images";
import type { BlobUrl } from "../../../util/types";
import { useRetainedImages } from "../../useRetainedImage";
import BatchFormField from "../Inputs/BatchFormField";

const MAX = 25;

function Image<
  Fields extends {
    image: BlobUrl | null;
    newBase64Image: string | null;
  },
  FieldOwner extends HasEditableFields<Fields> & {
    uploadGuard(): () => boolean;
    imageLoading?: boolean;
    cropSourceReady?: boolean;
  },
>({ fieldOwner, alt }: { fieldOwner: FieldOwner; alt: string }): React.ReactNode {
  const { t } = useTranslation("inventory");
  const { search } = useContext(SearchContext);
  // A batch form pins every selected record's image for as long as it is open.
  useRetainedImages(
    fieldOwner instanceof InventoryBaseRecordCollection
      ? fieldOwner.records
      : fieldOwner instanceof InventoryBaseRecord
        ? fieldOwner
        : null,
    "image",
  );
  const isFieldEditable = fieldOwner.isFieldEditable("image");
  let tooManytoBatchThis = false;
  if (search?.batchEditingRecords) {
    tooManytoBatchThis = search.batchEditingRecords.size > MAX;
  }
  const disabled = !isFieldEditable;
  const itemImage = fieldOwner.fieldValues.image;
  const downloading = Boolean(fieldOwner.imageLoading) && !itemImage;
  const placeholder = downloading ? (
    <Skeleton
      variant="rectangular"
      width={150}
      height={150}
      role="progressbar"
      aria-label={t("fields.image.loading")}
      sx={{ m: "10px auto" }}
    />
  ) : null;
  return (
    <BatchFormField
      value={itemImage}
      label={t("fields.image.label")}
      disabled={disabled}
      noValueLabel={tooManytoBatchThis ? t("fields.image.tooManyToEdit", { max: MAX }) : fieldOwner.noValueLabel.image}
      loadingPlaceholder={placeholder}
      explanation={itemImage ? t("fields.image.explanation") : null}
      canChooseWhichToEdit={fieldOwner.canChooseWhichToEdit && !tooManytoBatchThis}
      setDisabled={(checked) => {
        fieldOwner.setFieldEditable("image", checked);
      }}
      renderInput={({ value }) => (
        <>
          {placeholder}
          <ImageField
            storeImage={({ dataURL, file, stillCurrent = fieldOwner.uploadGuard() }) => {
              void (async () => {
                const scaledImage = await capImageAt1MB(file, dataURL);
                if (!stillCurrent()) return;
                fieldOwner.setFieldsDirty({
                  image: scaledImage,
                  newBase64Image: scaledImage,
                });
              })();
            }}
            uploadGuard={() => fieldOwner.uploadGuard()}
            cropDisabled={fieldOwner.cropSourceReady === false}
            imageAsObjectURL={value}
            disabled={disabled}
            height={150}
            width={150}
            id="preview-image-form-element"
            alt={alt}
          />
          {tooManytoBatchThis && <Alert severity="info">{t("fields.image.tooManyToEdit", { max: MAX })}</Alert>}
        </>
      )}
    />
  );
}

export default observer(Image);

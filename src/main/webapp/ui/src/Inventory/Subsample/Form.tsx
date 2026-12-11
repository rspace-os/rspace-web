import { useTheme } from "@mui/material/styles";
import Typography from "@mui/material/Typography";
import { observer } from "mobx-react-lite";
import type { ReactNode } from "react";
import { useTranslation } from "react-i18next";
import TransRichText from "@/modules/common/i18n/TransRichText";
import { Heading, HeadingContext } from "../../components/DynamicHeadingLevel";
import RecordTypeIcon from "../../components/RecordTypeIcon";
import type { Person } from "../../stores/definitions/Person";
import SubSampleModel from "../../stores/models/SubSampleModel";
import useStores from "../../stores/use-stores";
import AttachmentsField from "../components/Fields/Attachments/Attachments";
import BarcodesField from "../components/Fields/Barcodes/FormField";
import DescriptionField from "../components/Fields/Description";
import ExtraFields from "../components/Fields/ExtraFields/ExtraFields";
import IdentifiersField from "../components/Fields/Identifiers/Identifiers";
import ImageField from "../components/Fields/Image";
import LocationField from "../components/Fields/Location";
import NameField from "../components/Fields/Name";
import OwnerField from "../components/Fields/Owner";
import SampleField from "../components/Fields/Sample";
import TagsField from "../components/Fields/Tags";
import HistoricalVersionAlert from "../components/HistoricalVersionAlert";
import LimitedAccessAlert from "../components/LimitedAccessAlert";
import { RecordLink } from "../components/RecordLink";
import Stepper from "../components/Stepper/Stepper";
import StepperPanel from "../components/Stepper/StepperPanel";
import { setFormSectionError, useFormSectionError } from "../components/Stepper/StepperPanelHeader";
import Expiry from "../Sample/Fields/Expiry";
import TotalQuantity from "../Sample/Fields/Quantity";
import Source from "../Sample/Fields/Source";
import StorageTemperature from "../Sample/Fields/StorageTemperature";
import Fields from "../Sample/Fields/TemplateFields/Fields";
import Notes from "./Fields/Notes/Notes";
import Quantity from "./Fields/Quantity";

type OverviewSectionArgs = {
  activeResult: SubSampleModel;
};

const OverviewSection = observer(({ activeResult }: OverviewSectionArgs) => {
  const { t } = useTranslation("inventory");
  const formSectionError = useFormSectionError({
    editing: activeResult.editing,
    globalId: activeResult.globalId,
  });

  return (
    <StepperPanel
      icon="subsample"
      title={t("formSections.overview")}
      sectionName="overview"
      formSectionError={formSectionError}
      recordType="subSample"
    >
      <NameField
        fieldOwner={activeResult}
        record={activeResult}
        onErrorStateChange={(e) => {
          setFormSectionError(formSectionError, "name", e);
        }}
      />
      <OwnerField fieldOwner={activeResult} />
      {activeResult.readAccessLevel !== "public" && (
        <>
          <SampleField fieldOwner={activeResult} />
          <LocationField fieldOwner={activeResult} />
          <ImageField fieldOwner={activeResult} alt={t("subsample.imageAlt")} />
        </>
      )}
    </StepperPanel>
  );
});

type DetailsSectionArgs = {
  activeResult: SubSampleModel;
};

const DetailsSection = observer(({ activeResult }: DetailsSectionArgs) => {
  const { t } = useTranslation("inventory");
  const formSectionError = useFormSectionError({
    editing: activeResult.editing,
    globalId: activeResult.globalId,
  });

  return (
    <StepperPanel
      icon="subsample"
      title={t("formSections.details")}
      sectionName="details"
      formSectionError={formSectionError}
      recordType="subSample"
    >
      <Quantity
        fieldOwner={activeResult}
        quantityCategory={activeResult.quantityCategory}
        onErrorStateChange={(value) => setFormSectionError(formSectionError, "quantity", value)}
        parentSample={activeResult.sample}
      />
      <DescriptionField
        fieldOwner={activeResult}
        onErrorStateChange={(e) => setFormSectionError(formSectionError, "description", e)}
      />
      <TagsField fieldOwner={activeResult} />
    </StepperPanel>
  );
});

type SampleFieldsSectionArgs = {
  activeResult: SubSampleModel;
};

/**
 * The fields of the parent sample are shown in read-only view in both preview
 * and edit mode so that users may quickly retrieve information about the whole
 * sample, especially when editing the subsample. These fields are read-only by
 * virtue of the fact that the operation that puts the subsample
 * (`activeResult`) into edit mode has no effect on its `sample` property.
 */
const SampleFieldsSection = observer(({ activeResult }: SampleFieldsSectionArgs) => {
  const { t } = useTranslation("inventory");
  const theme = useTheme();
  return (
    <StepperPanel
      icon="sample"
      thickBorder
      title={t("formSections.sampleFields")}
      sectionName="sampleFields"
      /*
       * `formSectionError` is not necessary because these fields will always
       * be read-only, hence also why all of the `onErrorStateChange` props do
       * nothing
       */
      recordType="subSample"
    >
      <Heading
        variant="h6"
        sx={{
          borderBottom: theme.borders.card,
          lineHeight: 1.4,
          pl: 0.5,
        }}
      >
        <RecordTypeIcon
          record={{
            recordTypeLabel: "SAMPLE",
            iconName: "sample",
          }}
          style={{
            transform: "scale(0.8)",
          }}
        />{" "}
        {t("formSections.parentSample")}
      </Heading>
      <Typography variant="body2">
        <TransRichText
          i18nKey="inventory:subsample.sampleFieldsSection.parentSampleExplanation"
          values={{ alias: activeResult.alias.alias }}
          components={{ recordLink: <RecordLink record={activeResult.sample} /> }}
        />
      </Typography>
      <Heading
        variant="h6"
        sx={{
          borderBottom: theme.borders.card,
          lineHeight: 1.4,
          pl: 0.5,
        }}
      >
        <RecordTypeIcon
          record={{
            recordTypeLabel: "SAMPLE",
            iconName: "sample",
          }}
          style={{
            transform: "scale(0.8)",
          }}
        />{" "}
        {t("formSections.details")}
      </Heading>
      <HeadingContext>
        <TotalQuantity sample={activeResult.sample} onErrorStateChange={() => {}} />
        <Expiry fieldOwner={activeResult.sample} onErrorStateChange={() => {}} />
        <Source fieldOwner={activeResult.sample} />
        <StorageTemperature fieldOwner={activeResult.sample} onErrorStateChange={() => {}} />
        <DescriptionField fieldOwner={activeResult.sample} onErrorStateChange={() => {}} />
        <TagsField fieldOwner={activeResult.sample} inEditSession={activeResult.editing} />
      </HeadingContext>

      <Heading
        variant="h6"
        sx={{
          borderBottom: theme.borders.card,
          lineHeight: 1.4,
          pl: 0.5,
        }}
      >
        <RecordTypeIcon
          record={{
            recordTypeLabel: "SAMPLE",
            iconName: "sample",
          }}
          style={{
            transform: "scale(0.8)",
          }}
        />{" "}
        {t("formSections.customFields")}
      </Heading>
      <HeadingContext>
        <Fields sample={activeResult.sample} onErrorStateChange={() => {}} />
        <ExtraFields onErrorStateChange={() => {}} result={activeResult.sample} />
      </HeadingContext>
    </StepperPanel>
  );
});

type ExtaFieldSectionArgs = {
  activeResult: SubSampleModel;
};

const ExtaFieldSection = observer(({ activeResult }: ExtaFieldSectionArgs) => {
  const { t } = useTranslation("inventory");
  const formSectionError = useFormSectionError({
    editing: activeResult.editing,
    globalId: activeResult.globalId,
  });

  return (
    <StepperPanel
      icon="subsample"
      title={t("formSections.customFields")}
      sectionName="customFields"
      formSectionError={formSectionError}
      recordType="subSample"
    >
      <ExtraFields
        onErrorStateChange={(field, value) => setFormSectionError(formSectionError, field, value)}
        result={activeResult}
      />
    </StepperPanel>
  );
});

type NotesSectionArgs = {
  activeResult: SubSampleModel;
};

const NotesSection = observer(({ activeResult }: NotesSectionArgs) => {
  const { t } = useTranslation("inventory");
  const formSectionError = useFormSectionError({
    editing: activeResult.editing,
    globalId: activeResult.globalId,
  });

  return (
    <StepperPanel
      icon="subsample"
      title={t("formSections.notes")}
      sectionName="notes"
      formSectionError={formSectionError}
      recordType="subSample"
    >
      <Notes
        record={activeResult}
        onErrorStateChange={(value) => setFormSectionError(formSectionError, "notes", value)}
        hideLabel
      />
    </StepperPanel>
  );
});

function SubSampleForm(): ReactNode {
  const { t } = useTranslation("inventory");
  const {
    searchStore: { activeResult },
  } = useStores();
  if (!activeResult || !(activeResult instanceof SubSampleModel)) throw new Error("ActiveResult must be a SubSample");
  if (!activeResult.owner) throw new Error("Subsample does not have an owner");
  const owner: Person = activeResult.owner;

  return (
    <Stepper
      stickyAlert={activeResult.historicalVersion ? <HistoricalVersionAlert record={activeResult} /> : null}
      titleText={activeResult.name}
      resetScrollPosition={activeResult}
      factory={activeResult.factory}
    >
      <LimitedAccessAlert
        readAccessLevel={activeResult.readAccessLevel}
        whatLabel={t("subsample.limitedAccessLabel")}
        owner={owner}
      />
      {activeResult.readAccessLevel === "full" && <SampleFieldsSection activeResult={activeResult} />}
      <OverviewSection activeResult={activeResult} />
      {activeResult.readAccessLevel !== "public" && (
        <>
          <DetailsSection activeResult={activeResult} />
          <StepperPanel
            icon="subsample"
            title={t("formSections.barcodes")}
            sectionName="barcodes"
            recordType="subSample"
          >
            <BarcodesField fieldOwner={activeResult} factory={activeResult.factory} connectedItem={activeResult} />
          </StepperPanel>
        </>
      )}
      {activeResult.readAccessLevel === "full" && (
        <>
          <StepperPanel
            icon="subsample"
            title={t("formSections.identifiers")}
            sectionName="identifiers"
            recordType="subSample"
          >
            <IdentifiersField fieldOwner={activeResult} />
          </StepperPanel>
          <StepperPanel
            icon="subsample"
            title={t("formSections.attachments")}
            sectionName="attachments"
            recordType="subSample"
          >
            <AttachmentsField fieldOwner={activeResult} />
          </StepperPanel>
          <ExtaFieldSection activeResult={activeResult} />
          <NotesSection activeResult={activeResult} />
        </>
      )}
    </Stepper>
  );
}

export default observer(SubSampleForm);

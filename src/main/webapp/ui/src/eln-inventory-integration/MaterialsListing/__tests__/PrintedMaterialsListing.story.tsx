import { ThemeProvider } from "@mui/material/styles";
import { sampleAttrs } from "../../../stores/models/__tests__/SampleModel/mocking";
import { subsampleAttrs } from "../../../stores/models/__tests__/SubSampleModel/mocking";
import { ListOfMaterials } from "../../../stores/models/MaterialsModel";
import getRootStore from "../../../stores/stores/getRootStore";
import materialTheme from "../../../theme";
import PrintedMaterialsListing from "../PrintedMaterialsListing";

export const makeListOfMaterials = (id: number, name: string, count: number): ListOfMaterials => {
  // a known canEdit stops each list from fetching it
  getRootStore().materialsStore.canEdit = false;
  return new ListOfMaterials({
    id,
    name,
    description: `${name} description`,
    elnFieldId: 11,
    materials: Array.from({ length: count }, (_, i) => {
      const n = id * 100 + i;
      return {
        invRec: subsampleAttrs({
          id: n,
          globalId: `SS${n}`,
          name: `Subsample ${n}`,
          sample: sampleAttrs({ id: n, globalId: `SA${n}` }),
          quantity: { numericValue: 10, unitId: 3 },
        }),
        usedQuantity: { numericValue: 2, unitId: 3 },
      };
    }),
  });
};

export function PrintedMaterialsListingStory({ lists }: { lists: Array<ListOfMaterials> }) {
  return (
    <ThemeProvider theme={materialTheme}>
      <PrintedMaterialsListing listsOfMaterials={lists} />
    </ThemeProvider>
  );
}

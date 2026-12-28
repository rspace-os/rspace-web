import { type ShouldBlockFn, useBlocker, useRouter } from "@tanstack/react-router";
import {
  createContext,
  type ReactNode,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useState,
  useSyncExternalStore,
} from "react";
import { useTranslation } from "react-i18next";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/modules/common/ui/alert-dialog";
import { unloadPromptSuppressed } from "./leaveWithoutPrompt";

type Navigation = Parameters<ShouldBlockFn>[0];
type DirtyNavigationGuardProps = {
  dirty: boolean;
  pending?: boolean;
  /** Override when the editor's lifetime differs from the current pathname. */
  shouldBlockNavigation?: (navigation: Navigation) => boolean;
  onBlockNavigation?: () => void;
};
/** A navigation waiting for the confirmation, and the editor whose draft it transfers, if any. */
type HeldNavigation = {
  navigation: Navigation;
  exempt: symbol | undefined;
  resolve: (block: boolean) => void;
};

const pathnameChanges = ({ current, next }: Navigation) => current.pathname !== next.pathname;

function createRegistry() {
  const entries = new Map<symbol, DirtyNavigationGuardProps>();
  const listeners = new Set<() => void>();
  let revision = 0;
  let exemptEditor: symbol | undefined;
  let held: HeldNavigation | null = null;
  const changed = () => {
    revision += 1;
    for (const listener of listeners) listener();
  };
  const blocks = (id: symbol, entry: DirtyNavigationGuardProps, navigation: Navigation, exempt: symbol | undefined) =>
    id !== exempt && (entry.dirty || entry.pending) && (entry.shouldBlockNavigation ?? pathnameChanges)(navigation);
  return {
    update(id: symbol, entry: DirtyNavigationGuardProps) {
      entries.set(id, entry);
      changed();
    },
    /** Unregisters the editor; true when a held navigation already counted it, so that navigation leaves for it. */
    release(id: symbol) {
      const entry = entries.get(id);
      const counted = held !== null && entry !== undefined && blocks(id, entry, held.navigation, held.exempt);
      if (entries.delete(id)) changed();
      return counted;
    },
    /** The router starts checking client-side push/replace blockers during the navigate call. */
    navigateWithDraft(id: symbol, navigate: () => void) {
      const previous = exemptEditor;
      exemptEditor = id;
      try {
        navigate();
      } finally {
        exemptEditor = previous;
      }
    },
    getExemptEditor: () => exemptEditor,
    getBlockers(navigation: Navigation, exempt: symbol | undefined) {
      return [...entries].filter(([id, entry]) => blocks(id, entry, navigation, exempt));
    },
    hasUnsavedChanges: () => [...entries.values()].some((entry) => entry.dirty || entry.pending),
    getHeld: () => held,
    hold(navigation: HeldNavigation) {
      held = navigation;
      changed();
    },
    /** Resolves the held navigation once; a stale attempt is ignored. */
    settle(navigation: HeldNavigation, block: boolean) {
      if (held !== navigation) return;
      held = null;
      changed();
      navigation.resolve(block);
    },
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    getSnapshot: () => revision,
  };
}

type Registry = ReturnType<typeof createRegistry>;
const RegistryContext = createContext<Registry | null>(null);

/** Asks once before a navigation that would discard any registered editor's unsaved changes. Render inside the router. */
export function DirtyNavigationProvider({ children }: { children: ReactNode }) {
  const [registry] = useState(createRegistry);
  return (
    <RegistryContext.Provider value={registry}>
      {children}
      <NavigationConfirmation registry={registry} />
    </RegistryContext.Provider>
  );
}

/**
 * Registers an editor with the nearest `DirtyNavigationProvider` and returns controls for actions that save,
 * discard, or transfer its draft. Without a provider, as in a test with no router, it does nothing.
 */
export function useDirtyNavigationGuard({
  dirty,
  pending,
  shouldBlockNavigation,
  onBlockNavigation,
}: DirtyNavigationGuardProps) {
  const registry = useContext(RegistryContext);
  const [id] = useState(() => Symbol());
  useLayoutEffect(
    () => () => {
      registry?.release(id);
    },
    [registry, id],
  );
  useLayoutEffect(() => {
    registry?.update(id, { dirty, pending, shouldBlockNavigation, onBlockNavigation });
  }, [registry, id, dirty, pending, shouldBlockNavigation, onBlockNavigation]);

  return {
    /** True when a held departure already owns the next navigation for this editor. */
    release: useCallback(() => registry?.release(id) ?? false, [registry, id]),
    navigateWithDraft: useCallback(
      (navigate: () => void) => (registry ? registry.navigateWithDraft(id, navigate) : navigate()),
      [registry, id],
    ),
  };
}

/** For a form that only needs the prompt. */
export function DirtyNavigationGuard(props: DirtyNavigationGuardProps) {
  useDirtyNavigationGuard(props);
  return null;
}

function NavigationConfirmation({ registry }: { registry: Registry }) {
  const { t } = useTranslation("common");
  const { history } = useRouter();
  useSyncExternalStore(registry.subscribe, registry.getSnapshot, registry.getSnapshot);
  const held = registry.getHeld();
  const shouldBlockFn: ShouldBlockFn = useCallback(
    (navigation) => {
      if (registry.getHeld()) return true;
      const exempt = registry.getExemptEditor();
      const blockers = registry.getBlockers(navigation, exempt);
      if (blockers.length === 0) return false;
      const hold = (resolve: HeldNavigation["resolve"]) => {
        registry.hold({ navigation, exempt, resolve });
        for (const [, entry] of blockers) entry.onBlockNavigation?.();
      };
      if (navigation.action === "PUSH" || navigation.action === "REPLACE") {
        return new Promise<boolean>(hold);
      }

      // Let the router roll the browser back immediately. Awaiting a dialog
      // inside popstate lets another traversal change the first destination.
      const currentIndex = history.location.state.__TSR_index;
      const nextState: unknown = window.history.state;
      const nextIndex =
        nextState &&
        typeof nextState === "object" &&
        "__TSR_index" in nextState &&
        typeof nextState.__TSR_index === "number"
          ? nextState.__TSR_index
          : undefined;
      if (nextIndex === undefined || nextIndex === currentIndex) return new Promise<boolean>(hold);
      hold((block) => {
        if (block) return;
        // The confirmation already settled the shared blocker for this traversal.
        history.go(nextIndex - currentIndex, { ignoreBlocker: true });
      });
      return true;
    },
    [history, registry],
  );
  useBlocker({ shouldBlockFn, enableBeforeUnload: () => !unloadPromptSuppressed() && registry.hasUnsavedChanges() });

  useEffect(
    () => () => {
      const navigation = registry.getHeld();
      if (navigation) registry.settle(navigation, true);
    },
    [registry],
  );

  const blockers = held ? registry.getBlockers(held.navigation, held.exempt) : [];
  const blockerCount = blockers.length;
  const saving = blockers.some(([, entry]) => entry.pending);
  useEffect(() => {
    if (held && blockerCount === 0) registry.settle(held, false);
  }, [blockerCount, held, registry]);

  return (
    <AlertDialog open={held !== null} onOpenChange={(open) => !open && held && registry.settle(held, true)}>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>{t("dirtyNavigation.title")}</AlertDialogTitle>
          <AlertDialogDescription>{t("dirtyNavigation.message")}</AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel onClick={() => held && registry.settle(held, true)}>
            {t("actions.cancel")}
          </AlertDialogCancel>
          <AlertDialogAction
            variant="destructive"
            disabled={saving}
            onClick={() => held && registry.settle(held, false)}
          >
            {t("dirtyNavigation.leave")}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}

import { type ShouldBlockFn, useBlocker, useRouter } from "@tanstack/react-router";
import {
  createContext,
  type ReactNode,
  useCallback,
  useContext,
  useEffect,
  useLayoutEffect,
  useRef,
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

type Navigation = Parameters<ShouldBlockFn>[0];
type DirtyNavigationGuardProps = {
  dirty: boolean;
  pending?: boolean;
  /** Override when the editor's lifetime differs from the current pathname. */
  shouldBlockNavigation?: (navigation: Navigation) => boolean;
  onBlockNavigation?: () => void;
};

const pathnameChanges = ({ current, next }: Navigation) => current.pathname !== next.pathname;

function createRegistry() {
  const entries = new Map<symbol, DirtyNavigationGuardProps>();
  const listeners = new Set<() => void>();
  let revision = 0;
  let exemptEditor: symbol | undefined;
  let held: Pick<PendingNavigation, "navigation" | "exempt"> | null = null;
  const changed = () => {
    revision += 1;
    for (const listener of listeners) listener();
  };
  return {
    update(id: symbol, entry: DirtyNavigationGuardProps) {
      entries.set(id, entry);
      changed();
    },
    remove(id: symbol) {
      if (entries.delete(id)) changed();
    },
    release(id: symbol) {
      const entry = entries.get(id);
      const participates =
        held !== null &&
        held.exempt !== id &&
        entry !== undefined &&
        (entry.dirty || entry.pending) &&
        (entry.shouldBlockNavigation ?? pathnameChanges)(held.navigation);
      if (entries.delete(id)) changed();
      return Boolean(participates);
    },
    setHeld(attempt: typeof held) {
      held = attempt;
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
      return [...entries].filter(
        ([id, entry]) =>
          id !== exempt &&
          (entry.dirty || entry.pending) &&
          (entry.shouldBlockNavigation ?? pathnameChanges)(navigation),
      );
    },
    hasUnsavedChanges: () => [...entries.values()].some((entry) => entry.dirty || entry.pending),
    subscribe(listener: () => void) {
      listeners.add(listener);
      return () => listeners.delete(listener);
    },
    getSnapshot: () => revision,
  };
}

type Registry = ReturnType<typeof createRegistry>;
const RegistryContext = createContext<Registry | null>(null);

export function DirtyNavigationProvider({ children }: { children: ReactNode }) {
  const [registry] = useState(createRegistry);
  return (
    <RegistryContext.Provider value={registry}>
      {children}
      <NavigationConfirmation registry={registry} />
    </RegistryContext.Provider>
  );
}

/** Registers an editor and returns controls for actions that save, discard, or transfer its draft. */
export function useDirtyNavigationGuard({
  dirty,
  pending,
  shouldBlockNavigation,
  onBlockNavigation,
}: DirtyNavigationGuardProps) {
  const sharedRegistry = useContext(RegistryContext);
  const [registry] = useState(() => sharedRegistry ?? createRegistry());
  const [id] = useState(() => Symbol());
  useLayoutEffect(() => () => registry.remove(id), [registry, id]);
  useLayoutEffect(() => {
    registry.update(id, { dirty, pending, shouldBlockNavigation, onBlockNavigation });
  }, [registry, id, dirty, pending, shouldBlockNavigation, onBlockNavigation]);

  return {
    /** True when a held departure already owns the next navigation for this editor. */
    release: useCallback(() => registry.release(id), [registry, id]),
    navigateWithDraft: useCallback((navigate: () => void) => registry.navigateWithDraft(id, navigate), [registry, id]),
    confirmation: sharedRegistry ? null : <StandaloneConfirmation registry={registry} />,
  };
}

export function DirtyNavigationGuard(props: DirtyNavigationGuardProps) {
  return useDirtyNavigationGuard(props).confirmation;
}

function StandaloneConfirmation({ registry }: { registry: Registry }) {
  const router = useRouter({ warn: false });
  return router ? <NavigationConfirmation registry={registry} /> : null;
}

type PendingNavigation = {
  navigation: Navigation;
  exempt: symbol | undefined;
  resolve: (block: boolean) => void;
};

function NavigationConfirmation({ registry }: { registry: Registry }) {
  const { t } = useTranslation("common");
  const { history } = useRouter();
  useSyncExternalStore(registry.subscribe, registry.getSnapshot, registry.getSnapshot);
  const [pending, setPending] = useState<PendingNavigation | null>(null);
  const pendingRef = useRef<PendingNavigation | null>(null);
  const shouldBlockFn: ShouldBlockFn = useCallback(
    (navigation) => {
      if (pendingRef.current) return true;
      const exempt = registry.getExemptEditor();
      const blockers = registry.getBlockers(navigation, exempt);
      if (blockers.length === 0) return false;
      const hold = (resolve: PendingNavigation["resolve"]) => {
        const attempt = { navigation, exempt, resolve };
        pendingRef.current = attempt;
        registry.setHeld(attempt);
        for (const [, entry] of blockers) entry.onBlockNavigation?.();
        setPending(attempt);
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
  useBlocker({ shouldBlockFn, enableBeforeUnload: registry.hasUnsavedChanges });

  const settle = useCallback(
    (attempt: PendingNavigation, block: boolean) => {
      if (pendingRef.current !== attempt) return;
      pendingRef.current = null;
      registry.setHeld(null);
      setPending(null);
      attempt.resolve(block);
    },
    [registry],
  );
  useEffect(
    () => () => {
      pendingRef.current?.resolve(true);
      pendingRef.current = null;
      registry.setHeld(null);
    },
    [registry],
  );

  const blockers = pending ? registry.getBlockers(pending.navigation, pending.exempt) : [];
  const blockerCount = blockers.length;
  const saving = blockers.some(([, entry]) => entry.pending);
  useEffect(() => {
    if (pending && blockerCount === 0) settle(pending, false);
  }, [blockerCount, pending, settle]);

  return (
    <AlertDialog open={pending !== null} onOpenChange={(open) => !open && pending && settle(pending, true)}>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>{t("dirtyNavigation.title")}</AlertDialogTitle>
          <AlertDialogDescription>{t("dirtyNavigation.message")}</AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel onClick={() => pending && settle(pending, true)}>{t("actions.cancel")}</AlertDialogCancel>
          <AlertDialogAction
            variant="destructive"
            disabled={saving}
            onClick={() => {
              if (
                pending &&
                !registry.getBlockers(pending.navigation, pending.exempt).some(([, entry]) => entry.pending)
              )
                settle(pending, false);
            }}
          >
            {t("dirtyNavigation.leave")}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}

import { useCallback, useEffect, useRef, useState } from "react";
import { useFocusEffect } from "expo-router";
import { api, errorMessage } from "./api";

/**
 * Fetches a Worker endpoint and re-runs it whenever the screen regains focus, so
 * XP, streak and quest state stay correct after finishing a session.
 *
 * A null path means "not ready to fetch yet" (for example, a missing route param).
 */
export function useApi<T>(path: string | null, options: { refetchOnFocus?: boolean } = {}) {
  const { refetchOnFocus = true } = options;
  const [data, setData] = useState<T | null>(null);
  const [loading, setLoading] = useState(Boolean(path));
  const [refreshing, setRefreshing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const requestId = useRef(0);

  const load = useCallback(async (mode: "initial" | "refresh" = "initial") => {
    if (!path) return;
    const id = ++requestId.current;
    if (mode === "refresh") setRefreshing(true);
    else setLoading(true);
    try {
      const result = await api.request<T>(path);
      if (id === requestId.current) {
        setData(result);
        setError(null);
      }
    } catch (err) {
      if (id === requestId.current) {
        // Keep any previously loaded data on a refresh failure: a stale dashboard
        // is more useful on a flaky connection than an error screen.
        setError(errorMessage(err));
      }
    } finally {
      if (id === requestId.current) {
        setLoading(false);
        setRefreshing(false);
      }
    }
  }, [path]);

  useEffect(() => {
    if (!path) { setLoading(false); return; }
    void load("initial");
  }, [path, load]);

  useFocusEffect(
    useCallback(() => {
      if (!path || !refetchOnFocus) return;
      void load("refresh");
    }, [path, refetchOnFocus, load]),
  );

  return {
    data,
    loading,
    refreshing,
    error,
    reload: () => load("refresh"),
    setData,
  };
}

export type BlockRule = {
  id: string;
  label: string;
  packages: string[];
  /** Short id (`reel_recycler`) or full (`com.pkg:id/reel_recycler`). */
  viewIds: string[];
  blockWholeApp: boolean;
  urlBarIds: string[];
  /** Case-insensitive substrings matched against the url bar text; `*` is a wildcard. */
  urlPatterns: string[];
  enabled: boolean;
  note?: string;
};

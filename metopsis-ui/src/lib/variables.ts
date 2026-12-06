/** `name=value` per line; blank lines and `#` comments ignored. Sent as `?var=` (overrides `vars:`). */
export function parseVariables(text: string): string[] {
  return text
    .split("\n")
    .map((line) => line.trim())
    .filter((line) => line && !line.startsWith("#"));
}

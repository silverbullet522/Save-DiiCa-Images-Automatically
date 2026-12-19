// Local to this browser, independent of the download directory and the public catalog.
const prefix = "diica.";
const themes = ["system", "light", "dark"];
const layouts = ["grid", "list"];

/** Defaults still work in private browsing and when a saved setting is damaged. */
export function galleryPreferences(storage) {
  function read(name) {
    try {
      return (storage ?? localStorage).getItem(prefix + name);
    } catch {
      return null;
    }
  }

  function save(name, value) {
    try {
      (storage ?? localStorage).setItem(prefix + name, value);
      return true;
    } catch {
      return false;
    }
  }

  function readFavorites() {
    try {
      const keys = JSON.parse(read("favorites"));
      if (Array.isArray(keys)) return new Set(keys.filter((key) => typeof key === "string" && key.length));
    } catch {
      // Ignore invalid JSON without resetting the user's theme and layout.
    }
    return new Set();
  }

  let theme = read("theme");
  let layout = read("layout");
  let sound = read("sound") !== "off";
  if (!themes.includes(theme)) theme = "system";
  if (!layouts.includes(layout)) layout = "grid";
  const favorites = readFavorites();

  return {
    get theme() { return theme; },
    get layout() { return layout; },
    get sound() { return sound; },
    setSound(enabled) {
      sound = !!enabled;
      return save("sound", sound ? "on" : "off");
    },
    get favoriteCount() { return favorites.size; },
    resolvedTheme(systemDark) {
      return theme === "system" ? (systemDark ? "dark" : "light") : theme;
    },
    setTheme(value) {
      if (!themes.includes(value)) return false;
      theme = value;
      return save("theme", theme);
    },
    setLayout(value) {
      if (!layouts.includes(value)) return false;
      layout = value;
      return save("layout", layout);
    },
    isFavorite(key) { return favorites.has(key); },
    toggleFavorite(key) {
      // Use source + artist ID. Keep unavailable artists when a source is offline.
      if (!favorites.delete(key)) favorites.add(key);
      return save("favorites", JSON.stringify([...favorites]));
    },
  };
}

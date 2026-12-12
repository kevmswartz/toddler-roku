// Passphrase rules shared by the app and the Cloudflare Worker.

export const MIN_WORDS = 5;

const WORDS = `acorn anchor apple apron arrow autumn bagel baker balloon banana banjo barn basket beach beaver bell
berry bicycle biscuit blanket blossom boat bottle bridge bubble bucket butter button cabin cactus camel candle canoe
carrot castle cherry circle cloud clover coconut comet cookie copper coral cotton cricket crown cup daisy dolphin donkey
dragon drum duck eagle echo elbow ember engine falcon feather fiddle finch flute forest fossil fountain fox frog galaxy
garden ginger giraffe globe goose grape guitar hammer harbor hazel hedge helmet honey horse igloo island ivory jacket
jelly jigsaw jungle kettle kitten koala ladder lantern lemon leopard lettuce lighthouse lilac lion lizard lobster magnet
mango maple marble meadow melon mitten monkey moon mountain muffin mustard needle nickel noodle nutmeg oak ocean olive
onion orange orbit otter owl paddle pancake panda parrot peach peanut pebble pencil penguin pepper piano pickle pillow
pilot pine planet plum pocket pony popcorn potato pumpkin puppet puzzle quilt rabbit raccoon radio rainbow raven ribbon
river robin rocket rooster saddle salmon sandal scarf seagull shadow shell silver slipper snail sparrow spider spoon
squirrel starfish stone sugar summer sunset swan table teapot thimble thunder tiger toast tomato tractor train trumpet
tulip tunnel turtle umbrella valley vanilla velvet violin waffle wagon walnut walrus whale whistle willow window winter
wizard wombat yogurt zebra zipper`.split(/\s+/);

// "Happy Tiger, moon…" and "happy-tiger-moon…" are the same passphrase. Returns null when it is too short.
export function normalizePassphrase(value) {
  const words = String(value ?? '').toLowerCase().match(/[a-z0-9]+/g) ?? [];
  const phrase = words.join('-');
  return words.length >= MIN_WORDS && phrase.length >= 15 && phrase.length <= 200 ? phrase : null;
}

export function makePassphrase() {
  const picks = new Set();
  while (picks.size < MIN_WORDS) {
    const [random] = crypto.getRandomValues(new Uint32Array(1));
    picks.add(WORDS[random % WORDS.length]);
  }
  return [...picks].join(' ');
}

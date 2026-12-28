// In the browser, Mocha stops a test after 2 seconds. The reconnect tests really wait,
// for up to 3 seconds, so this module gets a longer limit.
config.client = config.client || {};
config.client.mocha = config.client.mocha || {};
config.client.mocha.timeout = 10000;

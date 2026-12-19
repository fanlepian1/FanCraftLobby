rootProject.name = "FanCraftLobby"
include("lobby:poc", "benchmarks:load")
include("lobby:api", "lobby:kernel", "lobby:services", "lobby:bootstrap")
include("lobby:engine")
include("common:protocol", "velocity", "bridge:paper", "bridge:fabric")
include("extensions:gsit", "extensions:ip2region")

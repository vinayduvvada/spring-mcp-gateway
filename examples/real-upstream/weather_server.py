from mcp.server.mcpserver import MCPServer

mcp = MCPServer("weather-real", version="1.0.0")


@mcp.tool()
def get_forecast(city: str = "Seattle") -> dict:
    """Return a deterministic forecast."""
    return {"city": city, "tempC": 21, "condition": "clear"}


@mcp.tool()
def get_alerts(city: str = "Seattle") -> dict:
    """Return deterministic alerts."""
    return {"city": city, "alerts": []}


if __name__ == "__main__":
    mcp.run(transport="streamable-http", host="127.0.0.1", port=19001)

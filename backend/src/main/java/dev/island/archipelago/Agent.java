package dev.island.archipelago;

/** A role in the roundtable. persona is the full system prompt that fixes its stance and boundaries. */
public record Agent(String id, String name, String icon, String role, String persona) {}

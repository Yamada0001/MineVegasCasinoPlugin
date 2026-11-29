package com.minevegascasino.plugin.config;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

public record SymbolDef(String id, Material material, String name, int weight, double pair, double triple, int face) {
   public String coloredName() {
      return ChatColor.translateAlternateColorCodes('&', this.name);
   }

   public ItemStack icon() {
      return new ItemStack(this.material);
   }
}

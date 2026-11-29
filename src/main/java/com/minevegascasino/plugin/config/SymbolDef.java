package com.minevegascasino.plugin.config;

import com.minevegascasino.plugin.i18n.Msg;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

public record SymbolDef(String id, Material material, String name, int weight, double pair, double triple, int face) {
   public String coloredName() {
      return Msg.c(this.name);
   }

   public ItemStack icon() {
      return new ItemStack(this.material);
   }
}

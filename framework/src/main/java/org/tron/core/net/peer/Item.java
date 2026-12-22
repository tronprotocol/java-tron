package org.tron.core.net.peer;

import lombok.AccessLevel;
import lombok.Getter;
import org.tron.common.utils.Sha256Hash;
import org.tron.protos.Protocol.Inventory.InventoryType;

@Getter
public class Item {

  @Getter
  private final Sha256Hash hash;
  @Getter
  private final InventoryType type;
  @Getter
  private final long time;
  @Getter(AccessLevel.NONE)
  private final int idHash;


  public Item(Sha256Hash hash, InventoryType type) {
    this.hash = hash;
    this.type = type;
    this.time = System.currentTimeMillis();
    this.idHash = hash.hashCode();
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || this.getClass() != o.getClass()) {
      return false;
    }
    Item item = (Item) o;
    return hash.equals(item.getHash())
        && type.equals(item.getType());
  }

  @Override
  public int hashCode() {
    return idHash;
  }

  @Override
  public String toString() {
    return type + ":" + hash;
  }
}

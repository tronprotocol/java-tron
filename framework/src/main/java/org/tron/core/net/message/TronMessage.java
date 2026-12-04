/*
 * Copyright (c) [2016] [ <ether.camp> ]
 * This file is part of the ethereumJ library.
 *
 * The ethereumJ library is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * The ethereumJ library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with the ethereumJ library. If not, see <http://www.gnu.org/licenses/>.
 */

package org.tron.core.net.message;

import com.google.protobuf.CodedInputStream;
import java.io.IOException;
import org.tron.common.overlay.message.Message;
import org.tron.core.exception.P2pException;
import org.tron.core.exception.P2pException.TypeEnum;

public abstract class TronMessage extends Message {

  public TronMessage() {
  }

  public TronMessage(byte[] rawData) {
    super(rawData);
  }

  public TronMessage(byte type, byte[] rawData) {
    super(type, rawData);
  }

  /**
   * Throws BAD_MESSAGE with {@code reason} if {@code data} has more than {@code maxCount}
   * top-level fields with {@code fieldTag}. The fields are counted without being decoded.
   */
  protected static void checkRepeatedCount(byte[] data, int fieldTag, int maxCount,
      String reason) throws IOException, P2pException {
    CodedInputStream input = CodedInputStream.newInstance(data);
    int count = 0;
    int tag;
    while ((tag = input.readTag()) != 0) {
      if (tag == fieldTag && ++count > maxCount) {
        throw new P2pException(TypeEnum.BAD_MESSAGE, reason);
      }
      if (!input.skipField(tag)) {
        break;
      }
    }
    input.checkLastTagWas(0);
  }
}

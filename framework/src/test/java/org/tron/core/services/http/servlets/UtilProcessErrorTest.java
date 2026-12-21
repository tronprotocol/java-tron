package org.tron.core.services.http.servlets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.protobuf.InvalidProtocolBufferException;
import java.io.UnsupportedEncodingException;
import java.security.InvalidParameterException;
import org.bouncycastle.util.encoders.DecoderException;
import org.bouncycastle.util.encoders.Hex;
import org.eclipse.jetty.http.BadMessageException;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.tron.core.config.args.Args;
import org.tron.core.exception.BadItemException;
import org.tron.core.exception.ContractExeException;
import org.tron.core.exception.ContractSizeNotEqualToOneException;
import org.tron.core.exception.ContractValidateException;
import org.tron.core.exception.HeaderNotFound;
import org.tron.core.exception.InvalidHttpParameterException;
import org.tron.core.exception.ItemNotFoundException;
import org.tron.core.exception.MaintenanceUnavailableException;
import org.tron.core.exception.NonUniqueObjectException;
import org.tron.core.exception.ZkProofValidateException;
import org.tron.core.exception.ZksnarkException;
import org.tron.json.JSONException;
import org.tron.json.JSONObject;

public class UtilProcessErrorTest {

  private static final String INTERNAL_SERVER_ERROR = "internal server error";
  private static final String RATE_LIMITER_ERROR_MSG = "lack of computing resources";

  @Test
  public void exactCompatibilityTypesPreserveNonBlankMessage() throws Exception {
    assertError(new JsonFormat.ParseException("1:2: invalid \"field\"\nvalue"),
        "1:2: invalid \"field\"\nvalue");
    assertError(new ContractValidateException("balance is not sufficient"),
        "balance is not sufficient");
    assertError(new ContractSizeNotEqualToOneException(
            "contract size should be exactly 1, this is extend feature ,actual :2"),
        "contract size should be exactly 1, this is extend feature ,actual :2");
    assertError(new MaintenanceUnavailableException("maintenance in progress"),
        "maintenance in progress");
    assertError(new InvalidHttpParameterException("invalid key [id]: expect a 64-bit integer"),
        "invalid key [id]: expect a 64-bit integer");
  }

  @Test
  public void businessErrorTypesPreserveNonBlankMessage() throws Exception {
    String[] messages = {
        "To get more than one asset, please use getAssetIssueById syntax",
        "number: 9 is not found!",
        "the length of nsk's hexString should be 64",
        "Shielded transaction API is disabled; "
            + "set node.allowShieldedTransactionApi=true to enable.",
        "trigger contract to get nullifier error.",
        "number and hash do not match",
        Util.EVENTS_DEPRECATED_MSG,
        "order not found in store"
    };
    Exception[] errors = {
        new NonUniqueObjectException(messages[0]),
        new ItemNotFoundException(messages[1]),
        new BadItemException(messages[2]),
        new ZksnarkException(messages[3]),
        new ContractExeException(messages[4]),
        new IllegalArgumentException(messages[5]),
        new IllegalArgumentException(messages[6]),
        new IllegalStateException(messages[7])
    };

    for (int i = 0; i < errors.length; i++) {
      assertError(errors[i], messages[i]);
      assertServerError(errors[i], messages[i]);
    }
  }

  @Test
  public void requestBodyReadFailuresGetFixedTexts() throws Exception {
    long originalHttpMax = Args.getInstance().getHttpMaxMessageSize();
    try {
      Args.getInstance().setHttpMaxMessageSize(200);
      Exception tooLarge = new BadMessageException(413, "Request body is too large: 201>200");
      assertError(tooLarge, "body size is too big, the limit is 200");
      assertServerError(tooLarge, "body size is too big, the limit is 200");
    } finally {
      Args.getInstance().setHttpMaxMessageSize(originalHttpMax);
    }

    for (Exception charset : new Exception[] {
        new UnsupportedEncodingException("bogus"), new UnsupportedEncodingException()}) {
      assertError(charset, "unsupported charset in Content-Type");
      assertServerError(charset, "unsupported charset in Content-Type");
    }

    Exception[] others = {
        new BadMessageException(400, "Unable to parse form content"),
        new BadMessageException(415, "Unsupported Content-Encoding"),
        new BadMessageException(413, "subclass") { },
        new UnsupportedEncodingException("bogus") { }
    };
    for (Exception error : others) {
      assertError(error, INTERNAL_SERVER_ERROR);
    }
  }

  @Test
  public void unclassifiedTypesFailClosed() throws Exception {
    DecoderException decoder = assertThrows(DecoderException.class, () -> Hex.decode("zz"));
    Exception[] errors = {
        new NullPointerException("internal field name"),
        new JSONException("server serialization detail"),
        new InvalidProtocolBufferException("stored protobuf detail"),
        decoder,
        new HeaderNotFound("latest block not found"),
        new InvalidParameterException("base parameter detail"),
        new IllegalAccessException(RATE_LIMITER_ERROR_MSG),
        new IllegalAccessException("other access failure"),
        new ZkProofValidateException("wrapped validation detail", true)
    };

    for (Exception error : errors) {
      assertError(error, INTERNAL_SERVER_ERROR);
    }
  }

  @Test
  public void nullBlankAndSubclassMessagesFailClosed() throws Exception {
    assertError(null, INTERNAL_SERVER_ERROR);
    assertError(new JsonFormat.ParseException(null), INTERNAL_SERVER_ERROR);
    assertError(new JsonFormat.ParseException(""), INTERNAL_SERVER_ERROR);
    assertError(new JsonFormat.ParseException("  "), INTERNAL_SERVER_ERROR);
    assertError(new ContractValidateException("subclass message") { }, INTERNAL_SERVER_ERROR);
    assertError(new InvalidHttpParameterException(null), INTERNAL_SERVER_ERROR);
    assertError(new InvalidHttpParameterException(" "), INTERNAL_SERVER_ERROR);
  }

  @Test
  public void businessErrorTypesFailClosedForBlankMessagesAndSubclasses() throws Exception {
    Exception[] errors = {
        new NonUniqueObjectException(),
        new NonUniqueObjectException(new IllegalStateException("store detail")),
        new ItemNotFoundException(),
        new BadItemException(" "),
        new ZksnarkException(),
        new ContractExeException(""),
        new IllegalArgumentException(),
        new IllegalStateException(" "),
        new NonUniqueObjectException("subclass message") { },
        new ItemNotFoundException("subclass message") { },
        new BadItemException("subclass message") { },
        new ZksnarkException("subclass message") { },
        new ContractExeException("subclass message") { },
        new IllegalArgumentException("subclass message") { },
        new IllegalStateException("subclass message") { },
        new NumberFormatException(Util.EVENTS_DEPRECATED_MSG)
    };

    for (Exception error : errors) {
      assertError(error, INTERNAL_SERVER_ERROR);
    }
  }

  @Test
  public void auditedErrorWriterPreservesTextVerbatim() throws Exception {
    for (String audited : new String[] {Util.INVALID_ADDRESS_MSG, Util.RATE_LIMITER_ERROR_MSG}) {
      MockHttpServletResponse response = new MockHttpServletResponse();
      Util.writeAuditedError(audited, response);
      JSONObject body = JSONObject.parseObject(response.getContentAsString());
      assertEquals(audited, body.getString("Error"));
    }
  }

  @Test
  public void auditedErrorWriterWithNullMessageWritesEmptyObject() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    Util.writeAuditedError(null, response);
    assertEquals("{}", response.getContentAsString().trim());
  }

  @Test
  public void serverErrorChannelSanitizesLikeTheSharedPath() throws Exception {
    assertServerError(new NullPointerException("internal field name"), INTERNAL_SERVER_ERROR);
    assertServerError(new ContractValidateException("balance is not sufficient"),
        "balance is not sufficient");
  }

  @Test
  public void customErrorHandlerReplacesOnlyTheHandledType() throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    Util.processError(new ContractSizeNotEqualToOneException("size"), response,
        ContractSizeNotEqualToOneException.class, e -> "{\"custom\":\"" + e.getMessage() + "\"}");
    assertEquals("{\"custom\":\"size\"}", response.getContentAsString().trim());

    response = new MockHttpServletResponse();
    Util.processError(new ContractValidateException("balance is not sufficient"), response,
        ContractSizeNotEqualToOneException.class, e -> "unused");
    assertEquals("balance is not sufficient",
        JSONObject.parseObject(response.getContentAsString()).getString("Error"));
  }

  private static void assertServerError(Exception error, String expected) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    Util.processServerError(error, response);
    JSONObject body = JSONObject.parseObject(response.getContentAsString());
    assertEquals(expected, body.getString("Error"));
  }

  private static void assertError(Exception error, String expected) throws Exception {
    MockHttpServletResponse response = new MockHttpServletResponse();
    Util.processError(error, response);
    JSONObject body = JSONObject.parseObject(response.getContentAsString());
    assertEquals(expected, body.getString("Error"));
  }
}

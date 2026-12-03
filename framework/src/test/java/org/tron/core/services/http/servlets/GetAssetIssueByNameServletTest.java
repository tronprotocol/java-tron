package org.tron.core.services.http.servlets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.protobuf.ByteString;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.tron.common.utils.ByteArray;
import org.tron.core.exception.NonUniqueObjectException;
import org.tron.json.JSONObject;
import org.tron.protos.contract.AssetIssueContractOuterClass.AssetIssueContract;

public class GetAssetIssueByNameServletTest extends BaseHttpTest {

  private GetAssetIssueByNameServlet servlet;
  private final ByteString data =
      ByteString.copyFrom(ByteArray.fromHexString("74657374"));

  @Override
  protected void setUpMocks() throws Exception {
    servlet = new GetAssetIssueByNameServlet();
    injectWallet(servlet);
    when(wallet.getAssetIssueByName(any())).thenReturn(null);
  }

  @Test
  public void testPost() throws Exception {
    String jsonParam = "{\"value\": \"74657374\"}";
    MockHttpServletRequest request = postRequest(jsonParam);

    MockHttpServletResponse response = newResponse();
    servlet.doPost(request, response);
    verify(wallet).getAssetIssueByName(eq(data));
    String content = response.getContentAsString();
    assertFalse("Should not contain error", content.contains("\"Error\""));
    assertEquals("{}" + System.lineSeparator(), content);
  }

  @Test
  public void testGet() throws Exception {
    MockHttpServletRequest request = getRequest("value", "74657374");

    MockHttpServletResponse response = newResponse();
    servlet.doGet(request, response);
    verify(wallet).getAssetIssueByName(eq(data));
    String content = response.getContentAsString();
    assertFalse("Should not contain error", content.contains("\"Error\""));
    assertEquals("{}" + System.lineSeparator(), content);
  }

  @Test
  public void testPostReportsAmbiguousName() throws Exception {
    String message = "To get more than one asset, please use getAssetIssueById syntax";
    when(wallet.getAssetIssueByName(eq(data))).thenThrow(new NonUniqueObjectException(message));

    MockHttpServletResponse response = newResponse();
    servlet.doPost(postRequest("{\"value\": \"74657374\"}"), response);
    assertEquals(200, response.getStatus());
    assertEquals(message,
        JSONObject.parseObject(response.getContentAsString()).getString("Error"));
  }

  @Test
  public void testPostRejectsMalformedJsonBody() throws Exception {
    MockHttpServletResponse response = newResponse();
    servlet.doPost(postRequest("{\"value\": "), response);
    assertEquals(200, response.getStatus());
    assertEquals("INVALID JSON body",
        JSONObject.parseObject(response.getContentAsString()).getString("Error"));
    verify(wallet, never()).getAssetIssueByName(any());
  }

  @Test
  public void testPostRejectsUnsupportedCharset() throws Exception {
    MockHttpServletRequest request = postRequest("{\"value\": \"74657374\"}");
    request.setCharacterEncoding("bogus");
    MockHttpServletResponse response = newResponse();
    servlet.doPost(request, response);
    assertEquals(200, response.getStatus());
    assertEquals("unsupported charset in Content-Type",
        JSONObject.parseObject(response.getContentAsString()).getString("Error"));
    verify(wallet, never()).getAssetIssueByName(any());
  }

  @Test
  public void testPostRejectsBadFormEncoding() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setMethod("POST");
    request.setContentType("application/x-www-form-urlencoded");
    request.setContent("value=%zz".getBytes(StandardCharsets.UTF_8));
    MockHttpServletResponse response = newResponse();
    servlet.doPost(request, response);
    assertEquals(200, response.getStatus());
    assertEquals("INVALID form body",
        JSONObject.parseObject(response.getContentAsString()).getString("Error"));
    verify(wallet, never()).getAssetIssueByName(any());
  }

  @Test
  public void testPostReturnsAssetWhenFound() throws Exception {
    AssetIssueContract asset = AssetIssueContract.newBuilder()
        .setName(data)
        .setTotalSupply(5000L)
        .build();
    when(wallet.getAssetIssueByName(eq(data))).thenReturn(asset);

    MockHttpServletRequest request = postRequest("{\"value\": \"74657374\"}");
    MockHttpServletResponse response = newResponse();
    servlet.doPost(request, response);
    assertEquals(200, response.getStatus());
    String content = response.getContentAsString();
    assertTrue("Should contain total_supply", content.contains("total_supply"));
  }
}

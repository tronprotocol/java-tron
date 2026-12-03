package org.tron.core.services.http.servlets;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.tron.json.JSONObject;

public class GetZenPaymentAddressServletTest extends BaseHttpTest {

  private GetZenPaymentAddressServlet servlet;

  @Override
  protected void setUpMocks() throws Exception {
    servlet = new GetZenPaymentAddressServlet();
    injectWallet(servlet);
  }

  @Test
  public void testPostRejectsMalformedJsonBody() throws Exception {
    for (String body : new String[] {"{\"ivk\":", "[1]", "abc", "null", ""}) {
      MockHttpServletResponse response = newResponse();
      servlet.doPost(postRequest(body), response);
      assertEquals(body, 200, response.getStatus());
      assertEquals(body, "INVALID JSON body",
          JSONObject.parseObject(response.getContentAsString()).getString("Error"));
    }
    verifyNoInteractions(wallet);
  }
}

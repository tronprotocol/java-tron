package org.tron.core.services.http.servlets;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.verifyNoInteractions;

import org.apache.commons.lang3.StringUtils;
import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.tron.json.JSONObject;

public class CreateCommonTransactionServletTest extends BaseHttpTest {

  private CreateCommonTransactionServlet servlet;

  @Override
  protected void setUpMocks() throws Exception {
    servlet = new CreateCommonTransactionServlet();
    injectWallet(servlet);
  }

  @Test
  public void testPostReportsMissingOrUnknownContractTypeWithFixedText() throws Exception {
    String missing = CreateCommonTransactionServlet.MISSING_CONTRACT_TYPE;
    String invalid = CreateCommonTransactionServlet.INVALID_CONTRACT_TYPE;
    String[][] cases = {
        {"{}", missing},
        {"{\"contractType\":null}", missing},
        {"{\"contractType\":\"\"}", invalid},
        {"{\"contractType\":\"NoSuchContract\"}", invalid},
        {"{\"contractType\":\"" + StringUtils.repeat('X', 1000) + "\"}", invalid}
    };
    for (String[] c : cases) {
      MockHttpServletResponse response = newResponse();
      servlet.doPost(postRequest(c[0]), response);

      assertEquals(c[0], 200, response.getStatus());
      assertEquals(c[0], c[1],
          JSONObject.parseObject(response.getContentAsString()).getString("Error"));
    }
    verifyNoInteractions(wallet);
  }
}

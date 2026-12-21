package decodes.cwms;

import decodes.sql.DbKey;

/**
 * Bean returned by CwmsTimeSeriesDb.getDbConnection().
 */
public class CwmsConnectionInfo
{
    private DbKey dbOfficeCode = DbKey.NullKey;
    private final String dbUrl;
    private final String username;
    private final String password;
    private String dbOfficePrivilege = null;
    private final String office;

    public CwmsConnectionInfo(String editDatabaseLocation, String username, String password, String cwmsOfficeId)
    {
        this.dbUrl = editDatabaseLocation;
        this.username = username;
        this.password = password;
        this.office = cwmsOfficeId;
    }

    public DbKey getDbOfficeCode()
    {
        return dbOfficeCode;
    }

    public void setDbOfficeCode(DbKey dbOfficeCode)
    {
        this.dbOfficeCode = dbOfficeCode;
    }

    public String getOffice()
    {
        return this.office;
    }

    public String getDbUrl()
    {
        return this.dbUrl;
    }

    public String getUsername()
    {
        return this.username;
    }

    public String getPassword()
    {
        return this.password;
    }

    public String getDbOfficePrivilege()
    {
        return dbOfficePrivilege;
    }

    public void setDbOfficePrivilege(String dbOfficePrivilege)
    {
        this.dbOfficePrivilege = dbOfficePrivilege;
    }

    @Override
    public String toString()
    {
        StringBuilder builder = new StringBuilder();
        builder.append("CwmsConnectionInfo{");
        builder.append("priv=").append(this.dbOfficePrivilege).append(",")
               .append("OfficeCode=").append(dbOfficeCode.getValue()).append(",");
        if (!DbKey.isNull(dbOfficeCode))
        {
            builder.append("LoginInfo{")
                   .append("url=").append(dbUrl).append(",")
                   .append("user=").append(username).append(",")
                   .append("officeId=").append(office);
            builder.append("}");
        }
        else
        {
            builder.append("{uninitialized}");
        }
        builder.append("}");
        return builder.toString();
    }

    @Override
    public boolean equals(Object other) {
        if(!(other instanceof CwmsConnectionInfo))
        {
            return false;
        }
        else
        {
            CwmsConnectionInfo oc = (CwmsConnectionInfo)other;
            return this.dbOfficeCode == oc.dbOfficeCode
                && this.dbOfficePrivilege.equals(oc.dbOfficePrivilege)
                && this.dbUrl.equals(oc.dbUrl)
                && this.username.equals(oc.username);
        }
    }

}
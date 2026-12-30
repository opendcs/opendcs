/*
* Where Applicable, Copyright 2025 OpenDCS Consortium and/or its contributors
*
* Licensed under the Apache License, Version 2.0 (the "License"); you may not
* use this file except in compliance with the License. You may obtain a copy
* of the License at
*
*   http://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
* WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
* License for the specific language governing permissions and limitations
* under the License.
*/
package decodes.tsdb;

import java.util.Iterator;

import org.opendcs.utils.logging.OpenDcsLoggerFactory;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

import opendcs.dai.AlgorithmDAI;
import opendcs.dai.ComputationDAI;
import opendcs.dai.LoadingAppDAI;
import opendcs.dai.SiteDAI;
import opendcs.dai.TimeSeriesDAI;
import opendcs.dai.TsGroupDAI;
import decodes.db.Constants;
import decodes.db.DataType;
import decodes.db.SiteName;
import decodes.sql.DbKey;
import decodes.tsdb.xml.*;

/**
This is the Import program to read an xml file of comp meta data and
import it into the TSDB.
*/
public class ImportComp
{
    private final Logger log = OpenDcsLoggerFactory.getLogger();
    private SiteDAI siteDAO = null;
    final private boolean createTimeSeries;
    final private boolean noOverwrite;
    final private List<String> files;
    final private TimeSeriesDb theDb;
    private final List<String> errors = new ArrayList<>();

    //=======================================================================
    /**
     * Constructor called from main method after parsing arguments.
     */
    public ImportComp(TimeSeriesDb db, boolean createTimeSeries, boolean noOverwrite, List<String> files)
    {
        this.createTimeSeries = createTimeSeries;
        this.noOverwrite = noOverwrite;
        this.files = files;
        this.theDb = db;
    }

    /** Non-fatal errors recorded by the last runApp() execution. */
    public List<String> getErrors()
    {
        return List.copyOf(errors);
    }

    public boolean hasErrors()
    {
        return !errors.isEmpty();
    }

    /**
     * The run method.
     */
    public void runApp( )
    {
        errors.clear();
        siteDAO = theDb.makeSiteDAO();
        LoadingAppDAI loadingAppDao = theDb.makeLoadingAppDAO();
        AlgorithmDAI algorithmDao = theDb.makeAlgorithmDAO();
        ComputationDAI computationDAO = theDb.makeComputationDAO();
        TsGroupDAI groupDAO = theDb.makeTsGroupDAO();

        try
        {
            CompXio cx = new CompXio("ImportComp", theDb);
            for (String fn: files)
            {
                ArrayList<CompMetaData> metadata;
                try
                {
                    metadata = cx.readFile(fn);
                }
                catch(DbXmlException ex)
                {
                    log.atWarn()
                       .setCause(ex)
                       .log("Could not parse '{}'", fn);
                    errors.add(String.format("Could not parse '%s': %s", fn, ex.getMessage()));
                    continue;
                }
                log.info("Processing Timeseries groups.");
                //Write the TS groups from the metadata into the tmpTsGrpsList
                ArrayList<TsGroup> tmpTsGrpsList = new ArrayList<TsGroup>();
                for(CompMetaData mdobj: metadata)
                {
                    if (mdobj instanceof TsGroup)
                    {
                        tmpTsGrpsList.add((TsGroup)mdobj);
                    }
                }

                //Reorder the tmpTsGrpsList and
                //put all subgroups of a TS group in front of it
                ArrayList<TsGroup> tsGrpsList = sortTsGroupList(tmpTsGrpsList);
                log.info("Saving timeseries groups.");
                //Write the TS groups into the DB
                if (tsGrpsList != null)
                {
                    for (TsGroup g : tsGrpsList)
                    {
                        // Lookup the time series unique string
                        lookupObject(g, LookupObjectType.TsUniqStr, groupDAO);

                        // Lookup the site ID
                        lookupObject(g, LookupObjectType.SiteId, groupDAO);

                        // Lookup the subgroup ID
                        lookupObject(g, LookupObjectType.InclSubgrp, groupDAO);
                        lookupObject(g, LookupObjectType.ExclSubgrp, groupDAO);
                        lookupObject(g, LookupObjectType.IntsSubgrp, groupDAO);

                        // Write each TS group into the DB
                        try
                        {
                            TsGroup existingGrp = groupDAO.getTsGroupByName(g.getGroupName());
                            if (existingGrp != null)
                            {
                                if (noOverwrite)
                                {
                                    log.info("Skipping group '{}' because a group with "
                                           + "that name already exists in your database.",g.getGroupName());

                                    continue;
                                }
                                g.setGroupId(existingGrp.getGroupId());
                            }
                            log.info("Importing group '{}'", g.getGroupName());
                            groupDAO.writeTsGroup(g);
                        }
                        catch (DbIoException ex)
                        {
                            log.atWarn()
                               .setCause(ex)
                               .log("Could not import object of type '{}' of name '{}'",
                                    g.getObjectType(), g.getObjectName());
                            errors.add(String.format("Could not import %s '%s': %s",
                                    g.getObjectType(), g.getObjectName(), ex.getMessage()));
                        }
                    }
                }
                log.info("Loading Applications, Computations, and Algorithms.");
                //Import the app infos, the computations, and the algorithms
                for(CompMetaData mdobj : metadata)
                {
                    try
                    {
                        log.trace("Loading element of type {}", mdobj.getClass().getName());
                        if (mdobj instanceof CompAppInfo)
                        {
                            CompAppInfo cai = (CompAppInfo)mdobj;
                            if (noOverwrite)
                            {
                                try
                                {
                                    loadingAppDao.getComputationApp(cai.getAppName());
                                    // If it doesn't throw NoSuchObject, that means it exists.
                                    log.info("Skipping process '{}' because a process with that name "
                                            + "already exists in your database.", cai.getAppName());
                                    continue;
                                }
                                catch(NoSuchObjectException ex)
                                {
                                    log.info("No overwrite was set, but doesn't exist, will add to database.");
                                }
                            }
                            log.info("Importing process '{}'", cai.getAppName());
                            loadingAppDao.writeComputationApp(cai);
                        }
                        else if (mdobj instanceof DbComputation)
                        {
                            DbComputation comp = (DbComputation)mdobj;
                            for(Iterator<DbCompParm> dcpi = comp.getParms(); dcpi.hasNext();)
                            {
                                DbCompParm parm = dcpi.next();
                                try
                                {
                                    // Lookup the Site
                                    DbKey siteId = Constants.undefinedId;
                                    for(SiteName sn : parm.getSiteNames())
                                    {
                                        if ((siteId = siteDAO.lookupSiteID(sn)) != Constants.undefinedId)
                                        {
                                            break;
                                        }
                                    }
                                    if (siteId == Constants.undefinedId)
                                    {
                                        log.debug("Parm {} No site, assuming dynamic.", parm.getRoleName());
                                        continue;
                                    }
                                    parm.setSiteId(siteId);

                                    // Lookup the Data Type
                                    DataType dt = parm.getDataType();
                                    String dtCode = dt != null ? dt.getCode() : "";
                                    parm.setDataType(dt);

                                    // Lookup the Time Series
                                    try
                                    {
                                        theDb.setParmSDI(parm, siteId, dtCode);
                                    }
                                    catch (NoSuchObjectException ex)
                                    {
                                        log.info("Time Series for parm '{}' doesn't exist.", parm.getRoleName());
                                        if (!createTimeSeries)
                                        {
                                            log.warn("... and the -C (create TS) flag was not used.");
                                            throw ex;
                                        }
                                    }
                                    // get preferred name if one is provided.
                                    String nm = comp.getProperty(parm.getRoleName() + "_tsname");
                                    if (createTimeSeries)
                                    {
                                        TimeSeriesIdentifier tsid =
                                            theDb.transformTsidByCompParm(null, parm,
                                                true, true, nm);
                                    }
                                }
                                catch(NoSuchObjectException ex)
                                {
                                    String msg = "Computation '{}' problem resolving parameter {}";
                                    log.atWarn()
                                        .setCause(ex)
                                        .log(msg, comp.getName(), parm.getRoleName());
                                }
                                catch(BadTimeSeriesException ex)
                                {
                                    if (!comp.hasGroupInput())
                                    {
                                        String msg = "Non-Group Computation '{}' problem resolving parameter {}";
                                            log.atWarn()
                                            .setCause(ex)
                                            .log(msg, comp.getName(), parm.getRoleName());
                                    }
                                }
                            }
                            //Get the TS group ID
                            String tsGrpName = comp.getGroupName();
                            if (tsGrpName != null)
                            comp.setGroupId(groupDAO.getTsGroupByName(tsGrpName).getGroupId());

                            if (noOverwrite)
                            {
                                try
                                {
                                    computationDAO.getComputationByName(comp.getName());
                                    // If it doesn't throw NoSuchObject, that means it exists.
                                    log.info("Skipping computation '{}' because a computation with "
                                            + "that name already exists in your database.", comp.getName());
                                    continue;
                                }
                                catch(NoSuchObjectException ex) {}
                            }

                            log.info("Importing computation '{}'", comp.getName());
                            computationDAO.writeComputation(comp);
                        }
                        else if (mdobj instanceof DbCompAlgorithm)
                        {
                            DbCompAlgorithm algo = (DbCompAlgorithm)mdobj;
                            if (noOverwrite)
                            {
                                try
                                {
                                    algorithmDao.getAlgorithmId(algo.getName());
                                    // If it doesn't throw NoSuchObject, that means it exists.
                                    log.info("Skipping algorithm '{}' because an algorithm with "
                                            + "that name already exists in your database.", algo.getName());
                                    continue;
                                }
                                catch(NoSuchObjectException ex) {}
                            }
                            try(AlgorithmDAI tmpDao = this.theDb.makeAlgorithmDAO())
                            {
                                log.info("Importing algorithm '{}'", algo.getName());
                                tmpDao.writeAlgorithm(algo);
                            }
                        }
                    }
                    catch(DbIoException ex)
                    {
                        String msg = "Could not import {} {}";
                        log.atWarn()
                            .setCause(ex)
                            .log(msg, mdobj.getObjectType(), mdobj.getObjectName());
                        errors.add(String.format("Could not import %s '%s': %s",
                                mdobj.getObjectType(), mdobj.getObjectName(), ex.getMessage()));
                    }
                }
            }
        }
        finally
        {
            groupDAO.close();
            siteDAO.close();
            algorithmDao.close();
            loadingAppDao.close();
            computationDAO.close();
        }
    }

    /**
     * Sort the TS Group List with searching subgroups for each TS group and
     * putting them in the front of each referring TS group.
     *
     * @param theTsGrpList a TsGroup array list for sorting
     * @return ArrayList<TsGroup>: sorted TsGroup array list
     */
    protected ArrayList<TsGroup> sortTsGroupList(ArrayList<TsGroup> theTsGrpList)
    {
        if ((theTsGrpList == null) || (theTsGrpList.size() == 0))
        {
            return null;
        }

        ArrayList<TsGroup> retTsGrpList = new ArrayList<TsGroup>();
        ArrayList<TsGroup> searchTsGrpList = new ArrayList<TsGroup>();

        for (TsGroup tsGrp: theTsGrpList)
        {
            searchTsGrpList.clear();
            addTheTSGroup(tsGrp, theTsGrpList, retTsGrpList, searchTsGrpList);
        }

        theTsGrpList.clear();
        searchTsGrpList.clear();
        return retTsGrpList;
    }

     /**
      * Add a TS group object with its subgroups into retTsGrpList
      *
      * @param tsGrp
      * @param theTsGrpList
      * @param retTsGrpList
      * @param searchTsGrpList
      */
    private void addTheTSGroup(TsGroup tsGrp, ArrayList<TsGroup> theTsGrpList,
                               ArrayList<TsGroup> retTsGrpList, ArrayList<TsGroup> searchTsGrpList)
    {
        //tsGrp is null
        if (tsGrp == null)
        {
            return;
        }

        //tsGrp is found in retTsGrpList, so no need to add this object.
        if (findTsGroup(tsGrp, retTsGrpList) != null)
        {
            return;
        }

        TsGroup theFoundTsGrp = findTsGroup(tsGrp, theTsGrpList);
        //tsGrp is not found in theTsGrpList
        if (theFoundTsGrp == null)
        {
            return;
        }

        //If tsGrp appears in the searchTsGrpList, stop recursion
        if (searchTsGrpList != null)
        {
            if (findTsGroup(theFoundTsGrp, searchTsGrpList) != null)
            {
                return;
            }
            else
            {
                searchTsGrpList.add(theFoundTsGrp);
            }
        }

        //tsGrp is found in theTsGrpList, so do the following
        //Add theFoundTsGrp with its included subgroups into retTsGrpList
        for (TsGroup g: theFoundTsGrp.getIncludedSubGroups())
        {
            addTheTSGroup(g, theTsGrpList, retTsGrpList, searchTsGrpList);
        }

        //Add theFoundTsGrp with its excluded subgroups into retTsGrpList
        for (TsGroup g: theFoundTsGrp.getExcludedSubGroups())
        {
            addTheTSGroup(g, theTsGrpList, retTsGrpList, searchTsGrpList);
        }

        //Add theFoundTsGrp with its excluded subgroups into retTsGrpList
        for (TsGroup g: theFoundTsGrp.getIntersectedGroups())
        {
            addTheTSGroup(g, theTsGrpList, retTsGrpList, searchTsGrpList);
        }

        retTsGrpList.add(theFoundTsGrp);
    }

    private TsGroup findTsGroup(TsGroup tsGrp, ArrayList<TsGroup> theTsGrpList)
    {
        if ((tsGrp == null) || (theTsGrpList == null) || (theTsGrpList.size() == 0))
        {
            return null;
        }

        for (TsGroup g: theTsGrpList)
        {
            if (g.getGroupName().equals(tsGrp.getGroupName()))
            {
                return g;
            }
        }

        return null;
    }

    private enum LookupObjectType {TsUniqStr, SiteId, InclSubgrp, ExclSubgrp, IntsSubgrp };

    /**
     * Lookup if a certain object exists in the DB. If not, ignore it within the imported TS group
     *
     * @param tsGrp: TS group needs to be expanded for certain object
     * @param lookupObjType: a certain object type, TsUniqStr  - time series unique string;
     *                                              SiteId     - site ID;
     *                                              InclSubgrp - included subgroup
     *                                              ExclSubgrp - excluded subgroup
     */
    protected void lookupObject(TsGroup tsGrp, LookupObjectType lookupObjType, TsGroupDAI groupDAO)
    {
        ArrayList<Object> objList = new ArrayList<Object>();
        switch (lookupObjType)
        {
            case TsUniqStr:
            {
                for(String strObj: tsGrp.getTsMemberIDList())
                {
                    objList.add(strObj);
                }
                break;
            }
            case SiteId:
            {
                for(String strObj: tsGrp.getSiteNameList())
                {
                    objList.add(strObj);
                }
                break;
            }
            case InclSubgrp:
            {
                for(TsGroup subGrp: tsGrp.getIncludedSubGroups())
                {
                    objList.add(subGrp);
                }
                break;
            }
            case ExclSubgrp:
            {
                for(TsGroup subGrp: tsGrp.getExcludedSubGroups())
                {
                    objList.add(subGrp);
                }
                break;
            }
            case IntsSubgrp:
            {
                for(TsGroup subGrp: tsGrp.getIntersectedGroups())
                {
                    objList.add(subGrp);
                }
                break;
            }
        }

        String msgStr;
        for(Object obj: objList)
        {
            TimeSeriesDAI timeSeriesDAO = null;
            try
            {
                switch (lookupObjType)
                {
                    case TsUniqStr:
                    {
                        timeSeriesDAO = theDb.makeTimeSeriesDAO();
                        msgStr = " time series unique string does not exist.";
                        TimeSeriesIdentifier objId =
                            timeSeriesDAO.getTimeSeriesIdentifier((String)obj);
                        if (objId != null)
                        {
                            tsGrp.addTsMember(objId);
                        }
                        else
                        {
                            log.info("{}{}", obj.toString(), msgStr);
                        }
                        break;
                    }
                    case SiteId:
                    {
                        msgStr = "  site does not exist.";
                        DbKey objId = siteDAO.lookupSiteID((String)obj);
                        if (objId != Constants.undefinedId)
                        {
                            tsGrp.addSiteId(objId);
                        }
                        else
                        {
                            log.info("{}{}", obj.toString(), msgStr);
                        }
                      break;
                    }
                    case InclSubgrp:
                    {
                        msgStr = " subgroup does not exist.";
                        TsGroup objId = groupDAO.getTsGroupByName(((TsGroup)obj).getGroupName());
                        if (objId != null)
                        {
                            ((TsGroup)obj).setGroupId(objId.getGroupId());
                        }
                        else
                        {
                            log.info("{}{}", ((TsGroup)obj).getGroupName(), msgStr);
                        }
                        break;
                    }
                    case ExclSubgrp:
                    {
                        msgStr = " subgroup does not exist.";
                        TsGroup objId = groupDAO.getTsGroupByName(((TsGroup)obj).getGroupName());
                        if (objId != null)
                        {
                            ((TsGroup)obj).setGroupId(objId.getGroupId());
                        }
                        else
                        {
                            log.info("{}{}", ((TsGroup)obj).getGroupName(), msgStr);
                        }
                        break;
                    }
                }
            }
            catch (Exception ex)
            {
                log.atWarn()
                   .setCause(ex)
                   .log("Error during object lookup for group.");
            }
            finally
            {
                if (timeSeriesDAO != null)
                {
                    timeSeriesDAO.close();
                }
            }
        }
    }

    /**
     * The main method.
     * @param args command line arguments.
     */

}